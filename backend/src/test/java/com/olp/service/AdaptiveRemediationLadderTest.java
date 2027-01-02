package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.*;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import com.olp.security.ChildPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static com.olp.service.AdaptiveQuizService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Phase 3.5 Step 3 through the child (/api/slate) entry points: per-skill triggers, the remediation ladder,
 * confidence restore, pool exhaustion, latency gating and the one-pending-item guard.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdaptiveRemediationLadderTest {

    @Mock private AdaptiveQuizSessionRepository sessionRepository;
    @Mock private AdaptiveServedQuestionRepository servedRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuestionStatsRepository questionStatsRepository;
    @Mock private CourseRepository courseRepository;
    @Mock private AutoGradingService autoGradingService;
    @Mock private MasteryService masteryService;
    @Mock private ChildProfileRepository childProfileRepository;
    @Mock private SubtopicCooccurrenceRepository cooccurrenceRepository;
    @Mock private LlmOrchestrationService llm;

    @InjectMocks
    private AdaptiveQuizService service;

    private final ChildPrincipal principal = new ChildPrincipal(100, 7, "6-7");
    private ChildProfile child;
    private Course course;
    private AdaptiveQuizSession session;
    private final List<AdaptiveServedQuestion> store = new ArrayList<>();
    private final Map<Integer, Question> questions = new HashMap<>();
    private List<Question> bank = new ArrayList<>();
    private final List<StudentSubtopicMastery> masteryRows = new ArrayList<>();
    private final AdaptiveQuizServiceTest.FakeSkills skills = new AdaptiveQuizServiceTest.FakeSkills();
    private LlmOrchestrationService.DiagnosticResult nextDiagnosis;

    private Subtopic counting;
    private Subtopic subtraction;
    private Subtopic reading;
    private int nextQuestionId = 1000;

    @BeforeEach
    void setUp() {
        service.setChildProfileRepository(childProfileRepository);
        service.setCooccurrenceRepository(cooccurrenceRepository);
        service.setLlmOrchestrationService(llm);

        User parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
        course = new Course();
        course.setId(10);

        counting = skill(300, "Counting On", null);
        subtraction = skill(301, "2-Digit Subtraction", counting);
        reading = skill(302, "Silent E", null);

        session = new AdaptiveQuizSession();
        session.setId(55);
        session.setChildProfile(child);
        session.setCourse(course);
        session.setStatus(STATUS_IN_PROGRESS);
        session.setTargetLength(30);
        session.setQuestionsServed(0);

        when(childProfileRepository.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        when(sessionRepository.findByIdAndChildProfileId(55, 100)).thenReturn(Optional.of(session));
        when(sessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenAnswer(inv -> new ArrayList<>(store));
        when(servedRepository.save(any())).thenAnswer(inv -> {
            AdaptiveServedQuestion sq = inv.getArgument(0);
            if (!store.contains(sq)) store.add(sq);
            return sq;
        });
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenAnswer(inv -> new ArrayList<>(bank));
        when(questionRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(questions.get((Integer) inv.getArgument(0))));
        when(masteryService.getMasteryForCourse(any(MasteryService.Learner.class), eq(10))).thenAnswer(inv -> new ArrayList<>(masteryRows));
        when(masteryService.computeRecallProbability(any(), any())).thenReturn(0.9);
        when(masteryService.recordOutcome(any(MasteryService.Learner.class), any(), any(), any(), any(), any()))
                .thenAnswer(skills::record);
        when(autoGradingService.evaluateQuestion(any(), any())).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            String submitted = inv.getArgument(1);
            boolean right = q.getCorrectAnswer().equals(submitted);
            return new QuestionEvaluationResult(q.getId(), q.getQuestionType(),
                    right ? EvaluationStatus.CORRECT : EvaluationStatus.INCORRECT,
                    right ? BigDecimal.ONE : BigDecimal.ZERO, BigDecimal.ONE, submitted, q.getCorrectAnswer(), null, "", false);
        });
        when(llm.diagnoseAdaptiveMistake(any(), any(), any(), any(), any(), any())).thenAnswer(inv -> nextDiagnosis != null
                ? nextDiagnosis
                : new LlmOrchestrationService.DiagnosticResult(false, null, "CONCEPT_PRACTICE_NEEDED", "reason",
                        inv.getArgument(3), "Good try!", "JAVA_DETERMINISTIC", false).withConfidence(0.65));
    }

    // ---- session start -------------------------------------------------------------------------

    @Test
    void childSessionsRunOnlyOnK3Curriculum() {
        when(courseRepository.findById(10)).thenReturn(Optional.of(course));
        when(masteryService.isK3Curriculum(10)).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> service.startChildSession(principal, 10, 5));

        when(masteryService.isK3Curriculum(10)).thenReturn(true);
        when(sessionRepository.save(any())).thenAnswer(inv -> {
            AdaptiveQuizSession s = inv.getArgument(0);
            if (s.getId() == null) s.setId(77);
            return s;
        });
        AdaptiveSessionResponse res = service.startChildSession(principal, 10, 5);

        assertEquals(77, res.getSessionId());
        assertNull(res.getAttemptId());
        assertEquals(5, res.getTargetLength());
        verify(sessionRepository).save(argThat(s -> s.getChildProfile() == child));
        verify(masteryService).seedColdStartMastery(argThat((MasteryService.Learner l) -> l.child() == child), eq(course));

        // Another child's session is invisible
        assertThrows(ResourceNotFoundException.class,
                () -> service.getNextQuestionForChild(new ChildPrincipal(101, 7, "6-7"), 55));
        assertThrows(AccessDeniedException.class, () -> service.getNextQuestionForChild(null, 55));
    }

    // ---- 3.2 per-skill, evidence-based trigger ---------------------------------------------------

    @Test
    void missesOnDifferentSkillsDoNotIsolateWhicheverCameSecond() {
        play(item(subtraction, "MEDIUM"), false, 10);
        AdaptiveAnswerResponse second = play(item(reading, "MEDIUM"), false, 10);
        assertFalse(second.isRemediationMode(), "two misses on two skills are not evidence about either");
        assertEquals(2, second.getConsecutiveMisses());

        AdaptiveAnswerResponse third = play(item(subtraction, "MEDIUM"), false, 10);
        assertEquals(LEVEL_ISOLATE, third.getRemediationLevel());
        assertEquals(subtraction.getId(), session.getIsolatedSubtopicId());
    }

    @Test
    void aRepeatedHighConfidenceMisconceptionIsolatesAfterOneMiss() {
        nextDiagnosis = diagnosis("SUBTRACTION_SMALLER_FROM_LARGER", 0.96);
        play(item(subtraction, "MEDIUM"), false, 10);
        play(item(subtraction, "MEDIUM"), true, 10); // streak broken, tag remembered
        AdaptiveAnswerResponse res = play(item(subtraction, "MEDIUM"), false, 10);
        assertEquals(LEVEL_ISOLATE, res.getRemediationLevel(), "same misconception again: isolate on this miss");
    }

    @Test
    void aRepeatedLowConfidenceTagNeedsTheUsualTwoMisses() {
        nextDiagnosis = diagnosis("CONCEPT_PRACTICE_NEEDED", 0.65);
        play(item(subtraction, "MEDIUM"), false, 10);
        play(item(subtraction, "MEDIUM"), true, 10);
        assertEquals(LEVEL_FRONTIER, play(item(subtraction, "MEDIUM"), false, 10).getRemediationLevel());
    }

    // ---- 3.4 latency gating ---------------------------------------------------------------------

    @Test
    void rapidGuessesNeverTriggerIsolation() {
        AdaptiveAnswerResponse first = play(item(subtraction, "MEDIUM"), false, 1);
        AdaptiveAnswerResponse second = play(item(subtraction, "MEDIUM"), false, 1);
        assertEquals("RAPID_GUESS", first.getAttemptEvidence());
        assertEquals(LEVEL_FRONTIER, second.getRemediationLevel());
        verify(masteryService, times(2)).recordOutcome(any(MasteryService.Learner.class), any(), any(), eq(1),
                eq(AttemptEvidence.RAPID_GUESS), any());
    }

    @Test
    void twoTiredAnswersInARowEndTheSessionWarmly() {
        when(masteryService.expectedSeconds(any())).thenReturn(10.0);
        AdaptiveAnswerResponse first = play(item(subtraction, "MEDIUM"), false, 40);
        assertEquals("FATIGUE", first.getAttemptEvidence());
        assertFalse(first.isRestSuggested());
        assertEquals(LEVEL_FRONTIER, first.getRemediationLevel());

        AdaptiveAnswerResponse second = play(item(subtraction, "MEDIUM"), false, 45);
        assertTrue(second.isRestSuggested());
        assertTrue(second.isSessionCompleted());
        assertEquals(REST_MESSAGE, second.getGentleHint());
        assertEquals(STATUS_COMPLETED, session.getStatus());
        assertEquals(LEVEL_FRONTIER, second.getRemediationLevel(), "a tired child is never isolated");
    }

    // ---- 3.6 the ladder ---------------------------------------------------------------------------

    @Test
    void threeMissesInIsolationStepDownToTheParentSkillAndMasteryThereClimbsBack() {
        masteryRows.add(row(subtraction, -0.4, 2));
        masteryRows.add(row(counting, 0.0, 0));
        isolate(subtraction);

        for (int i = 0; i < 3; i++) {
            AdaptiveAnswerResponse miss = play(item(subtraction, "MEDIUM"), false, 10);
            assertEquals(i < 2 ? LEVEL_ISOLATE : LEVEL_PREREQUISITE, miss.getRemediationLevel());
        }
        assertEquals(counting.getId(), session.getIsolatedSubtopicId());
        assertEquals(subtraction.getId(), session.getLadderRootSubtopicId());
        assertEquals("Counting On", session.getIsolatedConcept());

        bank = new ArrayList<>(List.of(item(counting, "EASY"), item(counting, "EASY"), item(reading, "EASY")));
        AdaptiveNextQuestionResponse prereq = service.getNextQuestionForChild(principal, 55);
        assertEquals(SOURCE_PREREQUISITE, prereq.getSourceTag());
        assertEquals(LEVEL_PREREQUISITE, prereq.getRemediationLevel());
        answer(prereq, true, 10);
        AdaptiveAnswerResponse climbed = answer(service.getNextQuestionForChild(principal, 55), true, 10);

        assertEquals(LEVEL_ISOLATE, climbed.getRemediationLevel());
        assertEquals(subtraction.getId(), session.getIsolatedSubtopicId());
        assertEquals("2-Digit Subtraction", session.getIsolatedConcept());
    }

    @Test
    void aSkillWithNoPrerequisiteGoesToTheConcreteScaffoldGradedOnCompletion() {
        masteryRows.add(row(reading, -0.4, 2));
        when(cooccurrenceRepository.findNeighbors(reading.getId())).thenReturn(List.of());
        isolate(reading);
        for (int i = 0; i < 3; i++) play(item(reading, "MEDIUM"), false, 10);
        assertEquals(LEVEL_SCAFFOLD, session.getRemediationLevel());

        Question hard = item(reading, "HARD");
        Question easy = item(reading, "EASY");
        bank = new ArrayList<>(List.of(hard, easy));
        AdaptiveNextQuestionResponse scaffold = service.getNextQuestionForChild(principal, 55);
        assertTrue(scaffold.isScaffold());
        assertEquals(SOURCE_SCAFFOLD, scaffold.getSourceTag());
        assertEquals(easy.getId(), scaffold.getQuestionId(), "the most approachable item becomes the manipulative");

        // Not finished: stays on the scaffold. Graded on completion, so theta is not touched either way.
        AdaptiveAnswerRequest notDone = AdaptiveQuizServiceTest.answer(easy.getId(), "wrong", 30);
        notDone.setInteractionCompleted(false);
        AdaptiveAnswerResponse stay = service.submitAnswerForChild(principal, 55, notDone);
        assertEquals("SCAFFOLD", stay.getAttemptEvidence());
        assertEquals(LEVEL_SCAFFOLD, stay.getRemediationLevel());

        AdaptiveNextQuestionResponse again = service.getNextQuestionForChild(principal, 55);
        assertEquals(hard.getId(), again.getQuestionId());
        AdaptiveAnswerRequest done = AdaptiveQuizServiceTest.answer(hard.getId(), "wrong text, finished blocks", 30);
        done.setInteractionCompleted(true);
        AdaptiveAnswerResponse up = service.submitAnswerForChild(principal, 55, done);
        assertEquals(LEVEL_ISOLATE, up.getRemediationLevel());
        assertEquals(reading.getId(), session.getIsolatedSubtopicId());
        verify(masteryService, never()).recordOutcome(any(MasteryService.Learner.class), argThat(q -> q == easy || q == hard),
                any(), any(), any(), any());
        verify(llm, never()).diagnoseAdaptiveMistake(eq(easy.getQuestionText()), any(), any(), any(), any(), any());
    }

    @Test
    void withoutAParentThePrerequisiteIsTheStrongestCooccurringNeighbourThatIsAhead() {
        Subtopic place = skill(303, "Place Value", null);
        Subtopic behind = skill(304, "Number Bonds", null);
        Map<Integer, StudentSubtopicMastery> mastery = new HashMap<>();
        mastery.put(reading.getId(), row(reading, -0.5, 3));
        mastery.put(place.getId(), row(place, 0.3, 3));
        mastery.put(behind.getId(), row(behind, -0.9, 3));
        List<SubtopicCooccurrence> neighbours = List.of(
                pair(reading.getId(), behind.getId(), "0.900"),   // strongest link, but the child is weaker there
                pair(place.getId(), reading.getId(), "0.500"));
        when(cooccurrenceRepository.findNeighbors(reading.getId())).thenReturn(neighbours);

        RemediationLadder ladder = new RemediationLadder(masteryService);
        ladder.setCooccurrenceRepository(cooccurrenceRepository);
        assertSame(place, ladder.prerequisiteOf(reading.getId(), mastery));
        assertSame(counting, ladder.prerequisiteOf(subtraction.getId(), Map.of(subtraction.getId(), row(subtraction, 0, 1))));
        assertNull(ladder.prerequisiteOf(null, mastery));
    }

    @Test
    void anExhaustedDrillPoolIsAnExplicitTransitionSoRowAndClientAgree() {
        masteryRows.add(row(reading, -0.4, 2));
        isolate(reading);
        bank = new ArrayList<>(List.of(item(subtraction, "MEDIUM")));

        AdaptiveNextQuestionResponse next = service.getNextQuestionForChild(principal, 55);

        assertFalse(Boolean.TRUE.equals(next.getRemediationMode()));
        assertEquals(LEVEL_FRONTIER, next.getRemediationLevel());
        assertFalse(session.getRemediationMode(), "the row no longer claims remediation the client is not getting");
        assertEquals(LEVEL_FRONTIER, session.getRemediationLevel());
        assertNull(session.getIsolatedSubtopicId());
    }

    @Test
    void afterTwoMissesInTheLadderOneEasyWinFromTheStrongestSkillIsServedOffTheClock() {
        masteryRows.add(row(subtraction, -0.4, 2));
        masteryRows.add(row(reading, 2.0, 6));
        isolate(subtraction);
        when(cooccurrenceRepository.findNeighbors(anyInt())).thenReturn(List.of());
        subtraction.setParent(null);
        play(item(subtraction, "HARD"), false, 10);
        play(item(subtraction, "HARD"), false, 10);
        int served = session.getQuestionsServed();
        int isolationMisses = session.getIsolationMissCount();

        Question easyWin = item(reading, "EASY");
        bank = new ArrayList<>(List.of(item(subtraction, "HARD"), easyWin));
        AdaptiveNextQuestionResponse restore = service.getNextQuestionForChild(principal, 55);
        assertEquals(easyWin.getId(), restore.getQuestionId());
        assertEquals(SOURCE_CONFIDENCE_RESTORE, restore.getSourceTag());
        assertFalse(restore.isCountsTowardLength());
        assertEquals(served, session.getQuestionsServed(), "not counted toward target_length");

        answer(restore, false, 10);
        assertEquals(isolationMisses, session.getIsolationMissCount(), "the easy win never moves the ladder");
        assertEquals(LEVEL_ISOLATE, session.getRemediationLevel());

        AdaptiveNextQuestionResponse back = service.getNextQuestionForChild(principal, 55);
        assertEquals(SOURCE_ISOLATION, back.getSourceTag());
    }

    @Test
    void wordsWhereANumberBelongsAreNotAWrongAnswer() {
        Question q = item(subtraction, "MEDIUM");
        q.setQuestionType(QuestionType.NUMERICAL);
        when(autoGradingService.evaluateQuestion(q, "idk")).thenReturn(new QuestionEvaluationResult(q.getId(), QuestionType.NUMERICAL,
                EvaluationStatus.INVALID_SUBMISSION, BigDecimal.ZERO, BigDecimal.ONE, "idk", q.getCorrectAnswer(), null, "", false));
        bank = new ArrayList<>(List.of(q));
        AdaptiveNextQuestionResponse next = service.getNextQuestionForChild(principal, 55);

        AdaptiveAnswerResponse asked = service.submitAnswerForChild(principal, 55, AdaptiveQuizServiceTest.answer(q.getId(), "idk", 5));

        assertEquals("INVALID_SUBMISSION", asked.getEvaluationStatus());
        assertEquals(NUMBER_PLEASE, asked.getGentleHint());
        assertNull(store.get(0).getAnsweredAt(), "the question is still open");
        verify(masteryService, never()).recordOutcome(any(MasteryService.Learner.class), any(), any(), any(), any(), any());
        assertEquals("CORRECT", answer(next, true, 10).getEvaluationStatus());
    }

    // ---- 3.7 one pending item ---------------------------------------------------------------------

    @Test
    void repeatedNextCallsReturnThePendingItemAndASecondAnswerIsRefused() {
        bank = new ArrayList<>(List.of(item(subtraction, "MEDIUM"), item(reading, "MEDIUM")));
        AdaptiveNextQuestionResponse first = service.getNextQuestionForChild(principal, 55);
        AdaptiveNextQuestionResponse again = service.getNextQuestionForChild(principal, 55);
        assertEquals(first.getQuestionId(), again.getQuestionId());
        assertEquals(1, store.size());
        assertEquals(1, session.getQuestionsServed());

        answer(first, true, 10);
        assertThrows(IllegalStateException.class, () -> answer(first, false, 10), "a different answer comes too late");
    }

    @Test
    void anAnswerSentAgainAfterALostReplyGetsTheSavedReplyAndCountsOnce() {
        nextDiagnosis = ambiguousWithProbe();
        bank = new ArrayList<>(List.of(item(subtraction, "MEDIUM"), item(reading, "MEDIUM")));
        AdaptiveNextQuestionResponse first = service.getNextQuestionForChild(principal, 55);
        AdaptiveAnswerResponse lost = answer(first, false, 10);
        int misses = session.getConsecutiveMisses();

        AdaptiveAnswerResponse again = answer(first, false, 10);

        assertEquals("INCORRECT", again.getEvaluationStatus());
        assertEquals(lost.getGentleHint(), again.getGentleHint());
        assertEquals(lost.getMisconceptionTag(), again.getMisconceptionTag());
        assertEquals(lost.getFollowUpProbe(), again.getFollowUpProbe());
        assertEquals(lost.getRemediationLevel(), again.getRemediationLevel());
        assertEquals(misses, session.getConsecutiveMisses());
        verify(masteryService, times(1)).recordOutcome(any(MasteryService.Learner.class), any(), any(), any(), any(), any());

        session.setStatus("PAUSED");
        assertThrows(IllegalStateException.class, () -> answer(first, false, 10), "a pause comes first");
    }

    // ---- 4.3 disambiguating probe ---------------------------------------------------------------------

    @Test
    void anAmbiguousAnswerIsSettledByItsProbeWithoutCountingOrMovingTheta() {
        nextDiagnosis = ambiguousWithProbe();
        Question q = item(subtraction, "MEDIUM");
        AdaptiveAnswerResponse res = play(q, false, 10);
        assertEquals("AMBIGUOUS_REGROUPING", res.getMisconceptionTag());
        assertEquals("What is 43 - 17?", res.getFollowUpProbe());
        AdaptiveServedQuestion served = store.get(store.size() - 1);
        assertTrue(served.getProbeJson().contains("\"correctAnswer\":\"26\""), "the key stays server-side");
        int servedCount = session.getQuestionsServed();

        AdaptiveProbeAnswerRequest probe = new AdaptiveProbeAnswerRequest();
        probe.setQuestionId(q.getId());
        probe.setSubmittedAnswer("34");
        AdaptiveProbeResponse resolved = service.answerProbeForChild(principal, 55, probe);

        assertTrue(resolved.isResolved());
        assertEquals(K3MisconceptionClassifier.SFL, resolved.getMisconceptionTag());
        assertEquals("Trade 1 ten to get more ones.", resolved.getGentleHint());
        assertEquals(K3MisconceptionClassifier.SFL, served.getMisconceptionTag());
        assertEquals("Each column took the smaller digit.", served.getDiagnosedReason());
        verify(masteryService).recordMisconception(argThat((MasteryService.Learner l) -> l.child() == child),
                eq(subtraction.getId()), eq(K3MisconceptionClassifier.SFL));
        assertEquals(servedCount, session.getQuestionsServed(), "the probe is not a practice item");
        verify(masteryService, times(1)).recordOutcome(any(MasteryService.Learner.class), any(), any(), any(), any(), any());

        assertThrows(IllegalStateException.class, () -> service.answerProbeForChild(principal, 55, probe),
                "a probe is answered once");
    }

    @Test
    void aProbeAnswerMatchingNoCandidateLeavesTheDiagnosisAmbiguous() {
        nextDiagnosis = ambiguousWithProbe();
        Question q = item(subtraction, "MEDIUM");
        play(q, false, 10);
        AdaptiveProbeAnswerRequest probe = new AdaptiveProbeAnswerRequest();
        probe.setQuestionId(q.getId());
        probe.setSubmittedAnswer("26");
        AdaptiveProbeResponse res = service.answerProbeForChild(principal, 55, probe);
        assertFalse(res.isResolved());
        assertTrue(res.isProbeCorrect());
        assertEquals("AMBIGUOUS_REGROUPING", res.getMisconceptionTag());
        verify(masteryService, never()).recordMisconception(any(), any(), any());
    }

    @Test
    void distressInAProbeAnswerPausesTheSession() {
        nextDiagnosis = ambiguousWithProbe();
        Question q = item(subtraction, "MEDIUM");
        play(q, false, 10);
        AdaptiveProbeAnswerRequest probe = new AdaptiveProbeAnswerRequest();
        probe.setQuestionId(q.getId());
        probe.setSubmittedAnswer("nobody loves me");
        AdaptiveProbeResponse res = service.answerProbeForChild(principal, 55, probe);
        assertTrue(res.isSessionPaused());
        assertEquals(STATUS_PAUSED, session.getStatus());
        verify(masteryService, never()).recordMisconception(any(), any(), any());
    }

    @Test
    void anItemWithoutAProbeCannotBeProbed() {
        Question q = item(subtraction, "MEDIUM");
        play(q, false, 10);
        AdaptiveProbeAnswerRequest probe = new AdaptiveProbeAnswerRequest();
        probe.setQuestionId(q.getId());
        probe.setSubmittedAnswer("1");
        assertThrows(IllegalStateException.class, () -> service.answerProbeForChild(principal, 55, probe));
    }

    private static LlmOrchestrationService.DiagnosticResult ambiguousWithProbe() {
        Map<String, K3MisconceptionClassifier.Candidate> candidates = new LinkedHashMap<>();
        candidates.put(K3MisconceptionClassifier.SFL, new K3MisconceptionClassifier.Candidate("34", 0.95,
                "Each column took the smaller digit.", "Trade 1 ten to get more ones."));
        candidates.put(K3MisconceptionClassifier.FORGOT_BORROW, new K3MisconceptionClassifier.Candidate("36", 0.95,
                "The tens were not reduced.", "Count 1 less ten."));
        return new LlmOrchestrationService.DiagnosticResult(false, null, "AMBIGUOUS_REGROUPING", "fits two slips",
                "2-Digit Subtraction", "Try this one next.", "JAVA_DETERMINISTIC", false, false, 0.55,
                new K3MisconceptionClassifier.Probe("What is 43 - 17?", "26", candidates));
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private Subtopic skill(int id, String name, Subtopic parent) {
        Subtopic s = new Subtopic(course, parent, name, name.toLowerCase().replace(' ', '-'));
        s.setId(id);
        s.setBand("6-7");
        return s;
    }

    private StudentSubtopicMastery row(Subtopic s, double theta, int attempts) {
        StudentSubtopicMastery m = StudentSubtopicMastery.forChild(child, s);
        m.setTheta(BigDecimal.valueOf(theta));
        m.setAttempts(attempts);
        skills.set(s.getId(), theta);
        return m;
    }

    private static SubtopicCooccurrence pair(int a, int b, String score) {
        SubtopicCooccurrence c = mock(SubtopicCooccurrence.class);
        when(c.getSubtopicAId()).thenReturn(Math.min(a, b));
        when(c.getSubtopicBId()).thenReturn(Math.max(a, b));
        when(c.getScore()).thenReturn(new BigDecimal(score));
        return c;
    }

    private Question item(Subtopic s, String difficulty) {
        int id = nextQuestionId++;
        Question q = AdaptiveQuizServiceTest.numerical(id, "Item " + id, String.valueOf(id % 97), s);
        q.setDifficulty(difficulty);
        questions.put(id, q);
        return q;
    }

    private void isolate(Subtopic s) {
        session.setRemediationLevel(LEVEL_ISOLATE);
        session.setRemediationMode(true);
        session.setIsolatedSubtopicId(s.getId());
        session.setLadderRootSubtopicId(s.getId());
        session.setIsolatedConcept(s.getName());
    }

    /** Serves exactly {@code q} (it is the only unserved candidate) and answers it. */
    private AdaptiveAnswerResponse play(Question q, boolean right, Integer seconds) {
        bank = new ArrayList<>(List.of(q));
        AdaptiveNextQuestionResponse next = service.getNextQuestionForChild(principal, 55);
        assertEquals(q.getId(), next.getQuestionId());
        return answer(next, right, seconds);
    }

    private AdaptiveAnswerResponse answer(AdaptiveNextQuestionResponse next, boolean right, Integer seconds) {
        Question q = questions.get(next.getQuestionId());
        return service.submitAnswerForChild(principal, 55,
                AdaptiveQuizServiceTest.answer(q.getId(), right ? q.getCorrectAnswer() : "999", seconds));
    }

    private static LlmOrchestrationService.DiagnosticResult diagnosis(String tag, double confidence) {
        return new LlmOrchestrationService.DiagnosticResult(false, null, tag, "reason", "2-Digit Subtraction",
                "Try the ones first.", "JAVA_DETERMINISTIC", false).withConfidence(confidence);
    }
}
