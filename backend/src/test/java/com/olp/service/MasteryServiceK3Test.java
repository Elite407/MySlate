package com.olp.service;

import com.olp.entity.*;
import com.olp.repository.*;
import com.olp.service.MasteryService.Learner;
import com.olp.service.MasteryService.SkillUpdate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Step 3 behaviour of MasteryService for Option B child learners. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MasteryServiceK3Test {

    @Mock private StudentSubtopicMasteryRepository masteryRepository;
    @Mock private QuestionStatsRepository questionStatsRepository;
    @Mock private SubtopicRepository subtopicRepository;
    @Mock private QuestionSubtopicRepository questionSubtopicRepository;

    @InjectMocks
    private MasteryService masteryService;

    private ChildProfile child;
    private Learner learner;
    private Course course;
    private Subtopic addition;
    private Question question;
    private QuestionStats stats;
    private StudentSubtopicMastery row;

    @BeforeEach
    void setUp() {
        User parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_4_5);
        child.setId(100);
        learner = Learner.child(child);
        course = new Course();
        course.setId(10);
        addition = new Subtopic(course, null, "Adding within 10", "add-10");
        addition.setId(300);
        addition.setBand("4-5");

        question = new Question();
        question.setId(900);
        question.setDifficulty("MEDIUM");
        stats = new QuestionStats(question, BigDecimal.ZERO);
        row = StudentSubtopicMastery.forChild(child, addition);

        when(questionStatsRepository.findById(900)).thenReturn(Optional.of(stats));
        when(questionSubtopicRepository.findByQuestionIdWithSubtopic(900))
                .thenReturn(List.of(new QuestionSubtopic(question, addition, BigDecimal.ONE, "MANUAL")));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(100, 300)).thenReturn(Optional.of(row));
        when(masteryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(questionStatsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void childMasteryIsSeededAtTheDevelopmentalPriorOnTheChildsOwnRows() {
        Subtopic advanced = new Subtopic(course, null, "Regrouping", "regroup");
        advanced.setId(301);
        advanced.setBand("8-9");
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(addition, advanced));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(100, 300)).thenReturn(Optional.empty());
        when(masteryRepository.findByChildProfileIdAndSubtopicId(100, 301)).thenReturn(Optional.empty());

        masteryService.seedColdStartMastery(learner, course);

        verify(masteryRepository).save(argThat(m -> m.getSubtopic() == addition && m.getChildProfile() == child
                && m.getStudent() == null && m.getTheta().compareTo(new BigDecimal("-0.600")) == 0));
        verify(masteryRepository).save(argThat(m -> m.getSubtopic() == advanced
                && m.getTheta().compareTo(new BigDecimal("-1.300")) == 0));
        verify(masteryRepository, never()).findByStudentIdAndSubtopicId(any(), any());
    }

    @Test
    void aGuessMovesThetaAtAQuarterAndNeverExtendsTheMissStreak() {
        Map<Integer, SkillUpdate> guess = masteryService.recordOutcome(learner, question, BigDecimal.ZERO, 1,
                AttemptEvidence.RAPID_GUESS, "OPERATION_CONFUSION");
        double guessDrop = -row.getTheta().doubleValue();
        assertEquals(0, guess.get(300).consecutiveMisses(), "a guess is not evidence of a misconception");
        assertNull(row.getLastMisconceptionTag());
        assertEquals(new BigDecimal("1.000"), row.getHalfLifeDays(), "a guess does not reset spacing");

        row.setTheta(BigDecimal.ZERO);
        row.setAttempts(0);
        Map<Integer, SkillUpdate> careful = masteryService.recordOutcome(learner, question, BigDecimal.ZERO, 8,
                AttemptEvidence.CAREFUL, "OPERATION_CONFUSION");
        double carefulDrop = -row.getTheta().doubleValue();
        assertEquals(carefulDrop * 0.25, guessDrop, 0.002);
        assertEquals(1, careful.get(300).consecutiveMisses());
        assertNull(careful.get(300).previousMisconceptionTag());
        assertEquals("OPERATION_CONFUSION", row.getLastMisconceptionTag());
    }

    @Test
    void theExitStreakIgnoresFastCorrectAnswersAndAMissResetsIt() {
        stats.setAvgSeconds(new BigDecimal("20.00"));
        stats.setResponseSamples(4);
        stats.setTimesServed(4);
        row.setConsecutiveMisses(2);

        SkillUpdate fast = masteryService.recordOutcome(learner, question, BigDecimal.ONE, 3,
                AttemptEvidence.CAREFUL, null).get(300);
        assertEquals(0, fast.consecutiveMisses(), "any correct answer ends the miss streak");
        assertEquals(0, fast.consecutiveCorrect(), "3 s on a 20 s item is under 0.4x: not a considered answer");

        SkillUpdate considered = masteryService.recordOutcome(learner, question, BigDecimal.ONE, 12,
                AttemptEvidence.CAREFUL, null).get(300);
        assertEquals(1, considered.consecutiveCorrect());

        SkillUpdate miss = masteryService.recordOutcome(learner, question, BigDecimal.ZERO, 12,
                AttemptEvidence.CAREFUL, "X").get(300);
        assertEquals(0, miss.consecutiveCorrect());
        assertEquals(12, row.getLastResponseSeconds());
    }

    @Test
    void spacingIsRetrievabilityWeightedAndCappedByBand() {
        LocalDateTime now = LocalDateTime.now();
        // Correct right after the last correct answer: recall ~1, so the interval barely grows
        row.setHalfLifeDays(new BigDecimal("10.000"));
        row.setLastCorrectAt(now);
        masteryService.recordOutcome(learner, question, BigDecimal.ONE, 10, AttemptEvidence.CAREFUL, null);
        assertTrue(row.getHalfLifeDays().doubleValue() < 10.05, "massed practice earns almost nothing");

        // A long-forgotten skill recalled correctly grows a lot, but never past the 4-5 band's 30-day cap
        row.setHalfLifeDays(new BigDecimal("28.000"));
        row.setLastCorrectAt(now.minusDays(200));
        masteryService.recordOutcome(learner, question, BigDecimal.ONE, 10, AttemptEvidence.CAREFUL, null);
        assertEquals(new BigDecimal("30.000"), row.getHalfLifeDays());

        // Miss: hl * (0.4 + 0.3 r), floored at half a day. r is ~1 right after a correct answer.
        row.setHalfLifeDays(new BigDecimal("10.000"));
        row.setLastCorrectAt(now);
        masteryService.recordOutcome(learner, question, BigDecimal.ZERO, 10, AttemptEvidence.CAREFUL, "X");
        assertEquals(7.0, row.getHalfLifeDays().doubleValue(), 0.01);
        row.setHalfLifeDays(new BigDecimal("0.600"));
        row.setLastCorrectAt(null);
        masteryService.recordOutcome(learner, question, BigDecimal.ZERO, 10, AttemptEvidence.CAREFUL, "X");
        assertEquals(new BigDecimal("0.500"), row.getHalfLifeDays());
    }

    @Test
    void responseTimeMeanCountsOnlyTimedAnswers() {
        stats.setTimesServed(3);
        stats.setAvgSeconds(new BigDecimal("10.00"));
        stats.setResponseSamples(1);
        masteryService.recordOutcome(learner, question, BigDecimal.ONE, null, AttemptEvidence.CAREFUL, null);
        assertEquals(new BigDecimal("10.00"), stats.getAvgSeconds(), "an untimed answer leaves the mean alone");
        assertEquals(1, stats.getResponseSamples());
        masteryService.recordOutcome(learner, question, BigDecimal.ONE, 20, AttemptEvidence.CAREFUL, null);
        assertEquals(new BigDecimal("15.00"), stats.getAvgSeconds());
        assertEquals(2, stats.getResponseSamples());
        assertEquals(5, stats.getTimesServed());
        assertEquals(15.0, masteryService.expectedSeconds(question), 1e-9);
    }

    @Test
    void scaffoldAttemptsNeverTouchMastery() {
        assertTrue(masteryService.recordOutcome(learner, question, BigDecimal.ONE, 5, AttemptEvidence.SCAFFOLD, null).isEmpty());
        verify(masteryRepository, never()).save(any());
        verify(questionStatsRepository, never()).save(any());
    }

    @Test
    void childQueriesAndCurriculumDetection() {
        when(masteryRepository.findByChildProfileIdAndCourseId(100, 10)).thenReturn(List.of(row));
        assertEquals(List.of(row), masteryService.getMasteryForCourse(learner, 10));
        verify(masteryRepository, never()).findByStudentIdAndCourseId(any(), any());

        Subtopic legacy = new Subtopic(course, null, "Pointers", "pointers");
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(legacy));
        assertFalse(masteryService.isK3Curriculum(10));
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(legacy, addition));
        assertTrue(masteryService.isK3Curriculum(10));
        assertFalse(masteryService.isK3Curriculum(null));

        assertEquals("4-5", learner.ageBand());
        assertNull(Learner.of(new User()).ageBand());
    }
}
