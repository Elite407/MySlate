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
        when(masteryRepository.findByChildProfileIdAndCourseId(100, 10)).thenReturn(List.of());

        masteryService.seedColdStartMastery(learner, course);

        verify(masteryRepository).save(argThat(m -> m.getSubtopic() == addition && m.getChildProfile() == child
                && m.getTheta().compareTo(new BigDecimal("-0.600")) == 0));
        verify(masteryRepository).save(argThat(m -> m.getSubtopic() == advanced
                && m.getTheta().compareTo(new BigDecimal("-1.300")) == 0));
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

        Subtopic untagged = new Subtopic(course, null, "Pointers", "pointers");
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(untagged));
        assertFalse(masteryService.isK3Curriculum(10));
        when(subtopicRepository.findByCourseId(10)).thenReturn(List.of(untagged, addition));
        assertTrue(masteryService.isK3Curriculum(10));
        assertFalse(masteryService.isK3Curriculum(null));

        assertEquals("4-5", learner.ageBand());
    }

    // ---- rankForPractice: reading and writing studio order ------------------------------------------

    private Subtopic skill(int id, String band, Subtopic prerequisite) {
        Subtopic s = new Subtopic(course, prerequisite, "Skill " + id, "skill-" + id);
        s.setId(id);
        s.setBand(band);
        return s;
    }

    private QuestionSubtopic item(int questionId, Subtopic skill) {
        Question q = new Question();
        q.setId(questionId);
        q.setDifficulty("MEDIUM");
        return new QuestionSubtopic(q, skill, BigDecimal.ONE, "MANUAL");
    }

    private StudentSubtopicMastery mastery(Subtopic skill, String theta, int attempts, int misses, int correctStreak) {
        StudentSubtopicMastery m = StudentSubtopicMastery.forChild(child, skill);
        m.setTheta(new BigDecimal(theta));
        m.setAttempts(attempts);
        m.setConsecutiveMisses(misses);
        m.setConsecutiveCorrect(correctStreak);
        if (correctStreak > 0) m.setLastCorrectAt(LocalDateTime.now());
        return m;
    }

    private List<Integer> rankedSkills(List<QuestionSubtopic> items, StudentSubtopicMastery... rows) {
        when(masteryRepository.findByChildProfileIdAndCourseId(100, 10)).thenReturn(List.of(rows));
        return masteryService.rankForPractice(child, items).stream().map(i -> i.getSubtopic().getId()).toList();
    }

    @Test
    void aNewChildStartsAtTheirOwnLevelThenEasierThenLockedSkills() {
        child.setAgeBand("6-7");
        Subtopic easy = skill(1, "4-5", null);
        Subtopic own = skill(2, "6-7", easy);
        Subtopic hard = skill(3, "8-9", own);
        List<QuestionSubtopic> items = List.of(item(11, hard), item(12, easy), item(13, own));

        assertEquals(List.of(2, 1, 3), rankedSkills(items));
        assertEquals(3, rankedSkills(items, mastery(own, "0.300", 6, 0, 3)).get(0),
                "a strong prerequisite unlocks the harder skill");
    }

    @Test
    void repeatedMissesBringBackThePrerequisiteUntilItIsSolid() {
        child.setAgeBand("6-7");
        Subtopic easy = skill(1, "4-5", null);
        Subtopic own = skill(2, "6-7", easy);
        Subtopic otherOwn = skill(4, "6-7", null);
        List<QuestionSubtopic> items = List.of(item(12, easy), item(13, own), item(14, otherOwn));
        StudentSubtopicMastery struggling = mastery(own, "-0.250", 2, 2, 0);

        assertEquals(1, rankedSkills(items, struggling).get(0));
        assertNotEquals(1, rankedSkills(items, struggling, mastery(easy, "0.100", 2, 0, 2)).get(0),
                "two right in a row on the prerequisite ends the detour");
    }

    @Test
    void aSkillJustAnsweredCorrectlyGivesWayToOneNotTriedYet() {
        Subtopic done = skill(1, "4-5", null);
        Subtopic fresh = skill(2, "4-5", null);
        assertEquals(List.of(2, 1), rankedSkills(List.of(item(11, done), item(12, fresh)), mastery(done, "-0.450", 1, 0, 1)));
    }

    @Test
    void rankingKeepsEveryItemAndIsStableWithinADay() {
        Subtopic only = skill(1, "4-5", null);
        List<QuestionSubtopic> items = List.of(item(11, only), item(12, only), item(13, only), item(14, only));
        List<QuestionSubtopic> first = masteryService.rankForPractice(child, items);
        assertEquals(new HashSet<>(items), new HashSet<>(first));
        assertEquals(first, masteryService.rankForPractice(child, List.of(items.get(3), items.get(1), items.get(0), items.get(2))));
        assertEquals(items, masteryService.rankForPractice(null, items), "no child: leave the order alone");
    }

    /** One new child per age, from the first answer on: the same answers must read the same at every age. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(AgeBand.class)
    void theBordersAreFairAtEveryAge(AgeBand age) {
        child.setAgeBand(age.code());
        addition.setBand(age.code());
        question.setDifficulty(age == AgeBand.AGE_4_5 ? "EASY" : "MEDIUM"); // What the selector would pick for them.

        startAgain();
        answer(false);
        assertFalse(masteryService.isStrong(row), "one wrong answer is not strong");
        startAgain();
        answer(true);
        answer(true);
        assertFalse(masteryService.shouldIsolateSubtopic(row), "two right answers never need extra practice");
        assertFalse(masteryService.isStrong(row), "two answers are too few to call it strong");
        answer(true);
        answer(true);
        assertTrue(masteryService.isStrong(row), "four right answers in a row are strong");

        startAgain();
        answer(false);
        assertTrue(answer(false).low(), "two careful misses need extra practice");
        assertTrue(masteryService.shouldIsolateSubtopic(row));
        answer(true);
        assertFalse(answer(true).low(), "two right answers end it again");
    }

    private void startAgain() {
        row.setTheta(BigDecimal.valueOf(masteryService.initialTheta(learner, addition)));
        row.setAttempts(0);
        stats.setEloDifficulty(BigDecimal.valueOf(MasteryService.difficultyPrior(question.getDifficulty())));
    }

    private SkillUpdate answer(boolean right) {
        return masteryService.recordOutcome(learner, question, right ? BigDecimal.ONE : BigDecimal.ZERO, 10,
                AttemptEvidence.CAREFUL, null).get(300);
    }

    @Test
    void oneLongPauseDoesNotSpoilTheQuestionForEveryone() {
        for (int i = 0; i < 4; i++) masteryService.recordOutcome(learner, question, BigDecimal.ONE, 10, AttemptEvidence.CAREFUL, null);
        masteryService.recordOutcome(learner, question, BigDecimal.ONE, 3000, AttemptEvidence.FATIGUE, null);
        assertEquals(new BigDecimal("14.00"), stats.getAvgSeconds());
        assertEquals(AttemptEvidence.CAREFUL, AttemptEvidence.classify(8, stats.getAvgSeconds().doubleValue(), false, null,
                masteryService.tuning()), "a real mistake is still taken seriously");
    }
}
