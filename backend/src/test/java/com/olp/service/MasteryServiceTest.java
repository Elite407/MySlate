package com.olp.service;

import com.olp.entity.*;
import com.olp.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MasteryServiceTest {

    @Mock private StudentSubtopicMasteryRepository masteryRepository;
    @Mock private QuestionStatsRepository questionStatsRepository;
    @Mock private SubtopicRepository subtopicRepository;
    @Mock private QuestionSubtopicRepository questionSubtopicRepository;

    @InjectMocks
    private MasteryService masteryService;

    private MasteryService.Learner learner;
    private ChildProfile child;
    private Course course;
    private Subtopic recursion;
    private Subtopic complexity;

    @BeforeEach
    void setUp() {
        User parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(1);
        learner = MasteryService.Learner.child(child);
        course = new Course();
        course.setId(10);
        recursion = new Subtopic(course, null, "Recursion", "recursion");
        recursion.setId(100);
        complexity = new Subtopic(course, null, "Time Complexity", "time-complexity");
        complexity.setId(101);
    }

    @Test
    void testRecordOutcome_WeightedCreditAssignmentAndHalfLifeUpdate() {
        Question q = new Question();
        q.setId(50);
        q.setDifficulty("MEDIUM");

        StudentSubtopicMastery mRec = StudentSubtopicMastery.forChild(child, recursion);
        mRec.setTheta(BigDecimal.ZERO);
        StudentSubtopicMastery mComp = StudentSubtopicMastery.forChild(child, complexity);
        mComp.setTheta(BigDecimal.ZERO);

        when(questionStatsRepository.findById(50)).thenReturn(Optional.empty());
        when(questionSubtopicRepository.findByQuestionIdWithSubtopic(50)).thenReturn(List.of(
                new QuestionSubtopic(q, recursion, new BigDecimal("0.750"), "MANUAL"),
                new QuestionSubtopic(q, complexity, new BigDecimal("0.250"), "MANUAL")
        ));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 100)).thenReturn(Optional.of(mRec));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 101)).thenReturn(Optional.of(mComp));
        when(masteryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(questionStatsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        masteryService.recordOutcome(learner, q, BigDecimal.ONE, 15, AttemptEvidence.CAREFUL, null);

        assertTrue(mRec.getTheta().doubleValue() > mComp.getTheta().doubleValue());
        assertEquals(1, mRec.getAttempts());
        assertEquals(1, mRec.getCorrectCount());
    }

    @Test
    void testComputeRecallProbability_DecaysWithHalfLife() {
        StudentSubtopicMastery m = StudentSubtopicMastery.forChild(child, recursion);
        m.setHalfLifeDays(BigDecimal.valueOf(2.0));
        LocalDateTime now = LocalDateTime.now();
        m.setLastCorrectAt(now.minusDays(2));

        double p = masteryService.computeRecallProbability(m, now);
        assertEquals(0.5, p, 0.02);
    }

    @Test
    void testFiftyQuestionEloSimulation_ConvergesPositiveForStrongStudent() {
        Question q = new Question();
        q.setId(77);
        q.setDifficulty("MEDIUM");

        StudentSubtopicMastery mRec = StudentSubtopicMastery.forChild(child, recursion);
        QuestionStats stats = new QuestionStats(q, BigDecimal.ZERO);

        when(questionStatsRepository.findById(77)).thenReturn(Optional.of(stats));
        when(questionSubtopicRepository.findByQuestionIdWithSubtopic(77))
                .thenReturn(List.of(new QuestionSubtopic(q, recursion, BigDecimal.ONE, "MANUAL")));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 100)).thenReturn(Optional.of(mRec));
        when(masteryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(questionStatsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        for (int i = 0; i < 50; i++) {
            BigDecimal outcome = (i % 5 == 0) ? BigDecimal.ZERO : BigDecimal.ONE; // 80% accuracy
            masteryService.recordOutcome(learner, q, outcome, 10, AttemptEvidence.CAREFUL, null);
        }

        assertTrue(mRec.getTheta().doubleValue() > 0.5, "Strong student theta should converge positively");
        assertEquals(50, stats.getTimesServed());
    }

    @Test
    void testColdStartLookupHalfLifeDoublingAndBoundaries_KillsRemainingMutants() {
        // Null guards & empty lookups
        masteryService.seedColdStartMastery(null, course);
        masteryService.seedColdStartMastery(learner, null);
        verify(masteryRepository, never()).save(any());
        assertTrue(masteryService.getMasteryForCourse(null, 10).isEmpty());
        assertTrue(masteryService.getMasteryForCourse(learner, null).isEmpty());

        // seedColdStartMastery creates missing subtopics only
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(recursion, complexity));
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 100)).thenReturn(Optional.empty());
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 101))
                .thenReturn(Optional.of(StudentSubtopicMastery.forChild(child, complexity)));
        masteryService.seedColdStartMastery(learner, course);
        verify(masteryRepository, times(1)).save(argThat(m -> m.getSubtopic().getId().equals(100)));

        when(masteryRepository.findByChildProfileIdAndCourseId(1, 10))
                .thenReturn(List.of(StudentSubtopicMastery.forChild(child, recursion)));
        assertEquals(1, masteryService.getMasteryForCourse(learner, 10).size());

        // computeRecallProbability boundaries: null mastery/lastCorrectAt -> 0.5; halfLife <= 0 falls back to 1.0
        assertEquals(0.5, masteryService.computeRecallProbability(null, LocalDateTime.now()));
        StudentSubtopicMastery zeroHl = StudentSubtopicMastery.forChild(child, recursion);
        zeroHl.setHalfLifeDays(BigDecimal.ZERO);
        LocalDateTime now = LocalDateTime.now();
        zeroHl.setLastCorrectAt(now.minusDays(1));
        assertEquals(0.5, masteryService.computeRecallProbability(zeroHl, now), 0.01);

        // sigmoid & difficultyPrior exact checks
        assertEquals(0.5, MasteryService.sigmoid(0.0), 1e-9);
        assertEquals(-0.5, MasteryService.difficultyPrior("EASY"));
        assertEquals(0.5, MasteryService.difficultyPrior("HARD"));
        assertEquals(0.0, MasteryService.difficultyPrior(null));

        // recordOutcome: null guard, question.getSubtopics fallback, retrievability-weighted spacing, and the
        // response-time mean taken over timed samples only
        masteryService.recordOutcome(null, new Question(), BigDecimal.ONE, 5, AttemptEvidence.CAREFUL, null);
        Question q = new Question();
        q.setId(88);
        q.setDifficulty("HARD");
        q.setSubtopics(List.of(new QuestionSubtopic(q, recursion, BigDecimal.ONE, "MANUAL")));

        StudentSubtopicMastery m = StudentSubtopicMastery.forChild(child, recursion);
        m.setTheta(BigDecimal.ZERO);
        m.setAttempts(0);
        m.setHalfLifeDays(new BigDecimal("4.0"));
        m.setLastCorrectAt(now.minusHours(12));
        QuestionStats stats = new QuestionStats(q, new BigDecimal("0.50"));
        stats.setTimesServed(1);
        stats.setTimesCorrect(0);
        stats.setAvgSeconds(new BigDecimal("10.00"));
        stats.setResponseSamples(1);

        when(questionStatsRepository.findById(88)).thenReturn(Optional.of(stats));
        when(questionSubtopicRepository.findByQuestionIdWithSubtopic(88)).thenReturn(List.of());
        when(masteryRepository.findByChildProfileIdAndSubtopicId(1, 100)).thenReturn(Optional.of(m));
        when(masteryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(questionStatsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        masteryService.recordOutcome(learner, q, new BigDecimal("0.999"), 0, AttemptEvidence.CAREFUL, null);
        // recall after 12h on a 4-day half-life is 2^(-0.125) = 0.917: hl * (1 + 1.2 * 0.083) = 4.398
        assertEquals(new BigDecimal("4.398"), m.getHalfLifeDays());
        assertEquals(1, m.getAttempts());
        assertEquals(1, m.getCorrectCount());
        assertEquals(2, stats.getTimesServed());
        assertEquals(1, stats.getTimesCorrect());
        assertEquals(new BigDecimal("5.00"), stats.getAvgSeconds());
        assertEquals(2, stats.getResponseSamples());
        assertTrue(stats.getEloDifficulty().doubleValue() < 0.50);
    }

    @Test
    void testShouldIsolateSubtopicAndParentMasterySummary() {
        StudentSubtopicMastery weak = StudentSubtopicMastery.forChild(child, recursion);
        weak.setAttempts(3);
        weak.setTheta(new BigDecimal("-0.500"));
        assertTrue(masteryService.shouldIsolateSubtopic(weak));

        StudentSubtopicMastery strong = StudentSubtopicMastery.forChild(child, complexity);
        strong.setAttempts(4);
        strong.setTheta(new BigDecimal("0.650"));
        assertFalse(masteryService.shouldIsolateSubtopic(strong));

        when(masteryRepository.findByChildProfileIdAndCourseId(1, 10)).thenReturn(List.of(weak, strong));
        MasteryService.ParentMasterySummary summary = masteryService.summarizeParentMastery(learner, 10);
        assertEquals(List.of("Strong grasp of Time Complexity"), summary.strengths());
        assertEquals(List.of("Practicing next: Recursion"), summary.focusGaps());
    }
}
