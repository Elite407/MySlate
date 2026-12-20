package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.*;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdaptiveQuizServiceTest {

    @Mock private AdaptiveQuizSessionRepository sessionRepository;
    @Mock private AdaptiveServedQuestionRepository servedRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuestionStatsRepository questionStatsRepository;
    @Mock private CourseRepository courseRepository;
    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private QuizRepository quizRepository;
    @Mock private QuizAttemptRepository quizAttemptRepository;
    @Mock private QuizAttemptAnswerRepository quizAttemptAnswerRepository;
    @Mock private AutoGradingService autoGradingService;
    @Mock private MasteryService masteryService;

    @InjectMocks
    private AdaptiveQuizService adaptiveQuizService;

    private User student;
    private Course course;
    private AdaptiveQuizSession session;
    private Subtopic s1;
    private Subtopic s2;

    @BeforeEach
    void setUp() {
        student = new User("Alice", "alice@olp.com", "hash", "student", "active");
        student.setId(1);
        course = new Course();
        course.setId(10);

        s1 = new Subtopic(course, null, "Pointers", "pointers");
        s1.setId(100);
        s2 = new Subtopic(course, null, "Recursion", "recursion");
        s2.setId(101);

        session = new AdaptiveQuizSession();
        session.setId(55);
        session.setStudent(student);
        session.setCourse(course);
        session.setStatus("IN_PROGRESS");
        session.setTargetLength(5);
    }

    @Test
    void testGetNextQuestion_EnforcesSubtopicDiversityAndNoRepeats() {
        Question q1 = new Question();
        q1.setId(201);
        q1.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        q1.setQuestionText("Pointer question");
        q1.setRequiresManualGrading(false);
        q1.setSubtopics(List.of(new QuestionSubtopic(q1, s1, BigDecimal.ONE, "MANUAL")));

        Question q2 = new Question();
        q2.setId(202);
        q2.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        q2.setQuestionText("Recursion question");
        q2.setRequiresManualGrading(false);
        q2.setSubtopics(List.of(new QuestionSubtopic(q2, s2, BigDecimal.ONE, "MANUAL")));

        AdaptiveServedQuestion prev = new AdaptiveServedQuestion();
        prev.setQuestion(q1);
        prev.setOrderIndex(1);
        prev.setAnsweredAt(LocalDateTime.now());
        session.setQuestionsServed(1);

        when(sessionRepository.findByIdAndStudentId(55, 1)).thenReturn(Optional.of(session));
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of(prev));
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(q1, q2));
        when(masteryService.getStudentMasteryForCourse(1, 10)).thenReturn(List.of());
        when(questionStatsRepository.findById(any())).thenReturn(Optional.empty());
        doAnswer(inv -> inv.getArgument(0)).when(servedRepository).save(any());
        doAnswer(inv -> inv.getArgument(0)).when(sessionRepository).save(any());

        AdaptiveNextQuestionResponse next = adaptiveQuizService.getNextQuestion(student, 55);

        assertEquals(202, next.getQuestionId());
        assertEquals(2, next.getOrderIndex());
        assertEquals(List.of("Recursion"), next.getSubtopicNames());
        assertEquals("EXPLORATION", next.getSourceTag());
        assertNotNull(next.getPredictedCorrectProbability());
        assertEquals("MULTIPLE_CHOICE", next.getQuestionType());
        assertEquals("Recursion question", next.getQuestionText());
        verify(servedRepository).save(argThat(sq ->
                sq.getOrderIndex() == 2 && sq.getScoreBreakdown().contains("finalScore") && "EXPLORATION".equals(sq.getSourceTag())));
        verify(sessionRepository).save(argThat(s -> s.getQuestionsServed() == 2));
    }

    @Test
    void testStartSessionSubmitAnswerAndCompleteSession_CoversMasteryScoringAndBoundaries() {
        when(courseRepository.findById(999)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.startSession(student, 999, 5));

        when(courseRepository.findById(10)).thenReturn(Optional.of(course));
        when(enrollmentRepository.existsByStudentIdAndCourseId(1, 10)).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> adaptiveQuizService.startSession(student, 10, 5));

        when(enrollmentRepository.existsByStudentIdAndCourseId(1, 10)).thenReturn(true);
        when(quizRepository.findByCourseIdAndStatusOrderByCreatedAtDesc(10, QuizStatus.PUBLISHED)).thenReturn(List.of());
        when(quizRepository.save(any())).thenAnswer(inv -> {
            Quiz q = inv.getArgument(0);
            q.setId(70);
            return q;
        });
        when(quizAttemptRepository.countByQuizIdAndStudentId(70, 1)).thenReturn(2L);
        when(quizAttemptRepository.save(any())).thenAnswer(inv -> {
            QuizAttempt qa = inv.getArgument(0);
            qa.setId(80);
            return qa;
        });
        when(sessionRepository.save(any())).thenAnswer(inv -> {
            AdaptiveQuizSession s = inv.getArgument(0);
            if (s.getId() == null) s.setId(90);
            return s;
        });

        AdaptiveSessionResponse started = adaptiveQuizService.startSession(student, 10, 0);
        assertEquals(90, started.getSessionId());
        assertEquals(80, started.getAttemptId());
        assertEquals(10, started.getCourseId());
        assertEquals(10, started.getTargetLength()); // < 1 falls back to 10
        assertEquals(0, started.getQuestionsServed());
        assertEquals("IN_PROGRESS", started.getStatus());
        verify(masteryService).seedColdStartMastery(student, course);

        // Next question with mastery DUE_REVIEW vs WEAK_TAGS + QuestionStats
        StudentSubtopicMastery lowRecallMastery = new StudentSubtopicMastery();
        lowRecallMastery.setSubtopic(s1);
        lowRecallMastery.setTheta(new BigDecimal("-0.50"));
        lowRecallMastery.setAttempts(3);
        lowRecallMastery.setCorrectCount(1);
        lowRecallMastery.setHalfLifeDays(new BigDecimal("2.0"));

        Question dueQ = new Question();
        dueQ.setId(301);
        dueQ.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        dueQ.setQuestionText("Hard pointers");
        dueQ.setSubtopics(List.of(new QuestionSubtopic(dueQ, s1, BigDecimal.ONE, "MANUAL")));
        QuestionStats stats = new QuestionStats();
        stats.setQuestionId(301);
        stats.setEloDifficulty(new BigDecimal("0.40"));

        session.setQuestionsServed(4);
        List<AdaptiveServedQuestion> store = new ArrayList<>();
        when(sessionRepository.findByIdAndStudentId(55, 1)).thenReturn(Optional.of(session));
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenAnswer(inv -> new ArrayList<>(store));
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(dueQ));
        when(masteryService.getStudentMasteryForCourse(1, 10)).thenReturn(List.of(lowRecallMastery));
        when(masteryService.computeRecallProbability(eq(lowRecallMastery), any(LocalDateTime.class))).thenReturn(0.45);
        when(questionStatsRepository.findById(301)).thenReturn(Optional.of(stats));
        when(servedRepository.save(any())).thenAnswer(inv -> {
            AdaptiveServedQuestion sq = inv.getArgument(0);
            if (!store.contains(sq)) store.add(sq);
            return sq;
        });

        AdaptiveNextQuestionResponse dueResp = adaptiveQuizService.getNextQuestion(student, 55);
        assertEquals("DUE_REVIEW", dueResp.getSourceTag());

        // submitAnswer -> reaches targetLength (5 >= 5) -> completes session
        QuizAttempt attempt = new QuizAttempt();
        attempt.setId(80);
        session.setAttempt(attempt);
        session.setQuestionsServed(5);
        AdaptiveAnswerRequest ansReq = new AdaptiveAnswerRequest();
        ansReq.setQuestionId(301);
        ansReq.setSubmittedAnswer("A");
        ansReq.setResponseSeconds(12);

        when(questionRepository.findById(301)).thenReturn(Optional.of(dueQ));
        when(autoGradingService.evaluateQuestion(dueQ, "A")).thenReturn(
                new QuestionEvaluationResult(301, QuestionType.MULTIPLE_CHOICE, EvaluationStatus.CORRECT,
                        new BigDecimal("2.00"), new BigDecimal("2.00"), "A", "A", null, "Nice", false)
        );

        AdaptiveAnswerResponse ansResp = adaptiveQuizService.submitAnswer(student, 55, ansReq);
        assertTrue(ansResp.isSessionCompleted());
        assertEquals("CORRECT", ansResp.getEvaluationStatus());
        assertEquals(new BigDecimal("2.00"), ansResp.getAwardedMarks());
        verify(masteryService).recordOutcome(argThat(l -> l.student() == student), eq(dueQ), eq(new BigDecimal("1.0000")),
                eq(12), eq(AttemptEvidence.CAREFUL), isNull());
        verify(quizAttemptAnswerRepository).save(any(QuizAttemptAnswer.class));
        assertEquals("CAREFUL", ansResp.getAttemptEvidence());
        assertEquals(0, ansResp.getRemediationLevel());

        // 3.7: the same answer cannot be submitted twice
        session.setStatus("IN_PROGRESS");
        assertThrows(IllegalStateException.class, () -> adaptiveQuizService.submitAnswer(student, 55, ansReq));
        session.setStatus("COMPLETED");

        // completeSession & non-IN_PROGRESS guard on getNextQuestion
        AdaptiveSessionReportResponse report = adaptiveQuizService.completeSession(student, 55);
        assertEquals("COMPLETED", report.getStatus());
        assertEquals(55, report.getSessionId());
        assertEquals(1, report.getMasteryMap().size());
        assertEquals("pointers", report.getMasteryMap().get(0).getSlug());
        assertEquals(0.45, report.getMasteryMap().get(0).getRecallProbability());

        assertThrows(IllegalStateException.class, () -> adaptiveQuizService.getNextQuestion(student, 55));
    }

    @Test
    void testBranchesBoundariesAndErrorGuards_KillsMutants() {
        // Non-student skips enrollment, reuses non-exam practice quiz, targetLength=1 boundary
        User inst = new User("Inst", "inst@olp.com", "hash", "instructor", "active");
        inst.setId(2);
        Quiz examQuiz = new Quiz();
        examQuiz.setId(71);
        examQuiz.setIsExam(true);
        Quiz practiceQuiz = new Quiz();
        practiceQuiz.setId(72);
        practiceQuiz.setIsExam(false);

        when(courseRepository.findById(10)).thenReturn(Optional.of(course));
        when(quizRepository.findByCourseIdAndStatusOrderByCreatedAtDesc(10, QuizStatus.PUBLISHED))
                .thenReturn(List.of(examQuiz, practiceQuiz));
        when(quizAttemptRepository.countByQuizIdAndStudentId(72, 2)).thenReturn(0L);
        when(quizAttemptRepository.save(any())).thenAnswer(inv -> {
            QuizAttempt qa = inv.getArgument(0);
            qa.setId(88);
            return qa;
        });
        doAnswer(inv -> {
            AdaptiveQuizSession s = inv.getArgument(0);
            if (s != null && s.getId() == null) s.setId(99);
            return s;
        }).when(sessionRepository).save(any());

        AdaptiveSessionResponse sResp = adaptiveQuizService.startSession(inst, 10, 1);
        assertEquals(1, sResp.getTargetLength());
        assertEquals(88, sResp.getAttemptId());
        verify(enrollmentRepository, never()).existsByStudentIdAndCourseId(eq(2), anyInt());

        // Not-found guards
        when(sessionRepository.findByIdAndStudentId(999, 1)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.getNextQuestion(student, 999));
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.completeSession(student, 999));
        AdaptiveAnswerRequest ansReq = new AdaptiveAnswerRequest();
        ansReq.setQuestionId(201);
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.submitAnswer(student, 999, ansReq));

        when(sessionRepository.findByIdAndStudentId(55, 1)).thenReturn(Optional.of(session));
        when(questionRepository.findById(999)).thenReturn(Optional.empty());
        ansReq.setQuestionId(999);
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.submitAnswer(student, 55, ansReq));

        // getNextQuestion filters manual grading & falls back from empty diverse candidates + WEAK_TAGS sourceTag
        Question manualQ = new Question();
        manualQ.setId(401);
        manualQ.setRequiresManualGrading(true);
        Question sameSubQ = new Question();
        sameSubQ.setId(402);
        sameSubQ.setQuestionType(QuestionType.TRUE_FALSE);
        sameSubQ.setQuestionText("Strong subtopic Q");
        sameSubQ.setDifficulty("HARD");
        sameSubQ.setSubtopics(List.of(new QuestionSubtopic(sameSubQ, s1, BigDecimal.ONE, "MANUAL")));

        AdaptiveServedQuestion lastSame = new AdaptiveServedQuestion();
        lastSame.setQuestion(sameSubQ);
        lastSame.setOrderIndex(1);
        lastSame.setAnsweredAt(LocalDateTime.now());

        StudentSubtopicMastery highRecall = new StudentSubtopicMastery();
        highRecall.setSubtopic(s1);
        highRecall.setTheta(new BigDecimal("1.0"));
        highRecall.setAttempts(5);
        highRecall.setHalfLifeDays(new BigDecimal("10.0"));

        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of());
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(manualQ));
        assertThrows(ResourceNotFoundException.class, () -> adaptiveQuizService.getNextQuestion(student, 55));

        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of(lastSame));
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(manualQ, sameSubQ));
        Question untaggedQ = new Question();
        untaggedQ.setId(403);
        untaggedQ.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        untaggedQ.setQuestionText("Untagged Q");
        untaggedQ.setDifficulty("EASY");
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(manualQ, sameSubQ, untaggedQ));
        when(masteryService.getStudentMasteryForCourse(1, 10)).thenReturn(List.of(highRecall));
        when(masteryService.computeRecallProbability(eq(highRecall), any(LocalDateTime.class))).thenReturn(0.85);
        when(questionStatsRepository.findById(any())).thenReturn(Optional.empty());
        doAnswer(inv -> inv.getArgument(0)).when(servedRepository).save(any());
        doAnswer(inv -> inv.getArgument(0)).when(sessionRepository).save(any());

        // Same subtopic as last -> untaggedQ wins diversity filter and gets EXPLORATION or picks WEAK_TAGS when alone
        AdaptiveNextQuestionResponse r1 = adaptiveQuizService.getNextQuestion(student, 55);
        assertEquals(403, r1.getQuestionId());
        assertEquals(List.of(), r1.getSubtopicNames());

        // With only sameSubQ left, fallback to candidates occurs -> WEAK_TAGS because recall=0.85 => urgency=0.15 <= 0.4
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of());
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10)).thenReturn(List.of(sameSubQ));
        AdaptiveNextQuestionResponse weakResp = adaptiveQuizService.getNextQuestion(student, 55);
        assertEquals("WEAK_TAGS", weakResp.getSourceTag());

        // submitAnswer when questionsServed < targetLength (not completed yet) and maxMarks=0/null awarded fallback
        QuizAttempt att = new QuizAttempt();
        att.setId(80);
        session.setAttempt(att);
        session.setQuestionsServed(1);
        session.setTargetLength(5);
        ansReq.setQuestionId(403);
        ansReq.setSubmittedAnswer("B");
        ansReq.setResponseSeconds(5);
        AdaptiveServedQuestion servedUntagged = new AdaptiveServedQuestion();
        servedUntagged.setQuestion(untaggedQ);
        servedUntagged.setOrderIndex(1);
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of(servedUntagged));
        when(questionRepository.findById(403)).thenReturn(Optional.of(untaggedQ));
        when(autoGradingService.evaluateQuestion(untaggedQ, "B")).thenReturn(
                new QuestionEvaluationResult(403, QuestionType.MULTIPLE_CHOICE, EvaluationStatus.INCORRECT,
                        null, BigDecimal.ZERO, "A", "B", null, "Wrong", false)
        );
        AdaptiveAnswerResponse ansNotDone = adaptiveQuizService.submitAnswer(student, 55, ansReq);
        assertFalse(ansNotDone.isSessionCompleted());
        assertEquals(BigDecimal.ONE, ansNotDone.getMaxMarks());
        assertEquals(BigDecimal.ZERO, ansNotDone.getAwardedMarks());
        verify(masteryService).recordOutcome(argThat(l -> l.student() == student), eq(untaggedQ), eq(new BigDecimal("0.0000")),
                eq(5), eq(AttemptEvidence.CAREFUL), any());
        assertEquals(1, ansNotDone.getConsecutiveMisses());

        // 3.7: an item that was never served in this session cannot be answered
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenReturn(List.of());
        assertThrows(IllegalStateException.class, () -> adaptiveQuizService.submitAnswer(student, 55, ansReq));
    }

    @Test
    void testThreeStageMisconceptionDiagnosisIsolationAndHysteresisExit() {
        Subtopic subtractionSkill = new Subtopic(course, null, "2-Digit Subtraction", "two-digit-subtraction");
        subtractionSkill.setId(301);
        Subtopic readingSkill = new Subtopic(course, null, "Silent E", "silent-e");
        readingSkill.setId(302);

        Question qMiss1 = numerical(501, "What is 42 - 17?", "25", subtractionSkill);
        Question qMiss2 = numerical(502, "What is 53 - 28?", "25", subtractionSkill);
        Question qDrill1 = numerical(503, "What is 31 - 14?", "17", subtractionSkill);
        Question qDrill2 = numerical(505, "What is 62 - 35?", "27", subtractionSkill);
        Question qOther = new Question();
        qOther.setId(504);
        qOther.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        qOther.setQuestionText("Spell cake");
        qOther.setCorrectAnswer("cake");
        qOther.setSubtopics(List.of(new QuestionSubtopic(qOther, readingSkill, BigDecimal.ONE, "MANUAL")));

        List<AdaptiveServedQuestion> store = new ArrayList<>();
        for (Question q : List.of(qMiss1, qMiss2)) {
            AdaptiveServedQuestion sq = new AdaptiveServedQuestion();
            sq.setSession(session);
            sq.setQuestion(q);
            sq.setOrderIndex(store.size() + 1);
            store.add(sq);
        }

        QuizAttempt attempt = new QuizAttempt();
        attempt.setId(80);
        session.setAttempt(attempt);
        session.setQuestionsServed(2);
        session.setTargetLength(8);

        FakeSkills skills = new FakeSkills();
        when(sessionRepository.findByIdAndStudentId(55, 1)).thenReturn(Optional.of(session));
        when(servedRepository.findBySessionIdOrderByOrderIndex(55)).thenAnswer(inv -> new ArrayList<>(store));
        when(servedRepository.save(any())).thenAnswer(inv -> {
            AdaptiveServedQuestion sq = inv.getArgument(0);
            if (!store.contains(sq)) store.add(sq);
            return sq;
        });
        when(sessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(masteryService.getStudentMasteryForCourse(1, 10)).thenReturn(List.of());
        when(masteryService.recordOutcome(any(MasteryService.Learner.class), any(), any(), any(), any(), any()))
                .thenAnswer(skills::record);
        for (Question q : List.of(qMiss1, qMiss2, qDrill1, qDrill2)) {
            when(questionRepository.findById(q.getId())).thenReturn(Optional.of(q));
        }
        gradeWrong(qMiss1, "35");
        gradeWrong(qMiss2, "35");

        // Miss #1 diagnoses SUBTRACTION_SMALLER_FROM_LARGER; one miss is not enough evidence to isolate
        AdaptiveAnswerResponse resp1 = adaptiveQuizService.submitAnswer(student, 55, answer(501, "35", 9));
        assertEquals("SUBTRACTION_SMALLER_FROM_LARGER", resp1.getMisconceptionTag());
        assertFalse(resp1.isRemediationMode());
        assertEquals(0, resp1.getRemediationLevel());
        assertEquals(1, resp1.getConsecutiveMisses());
        assertNotNull(resp1.getGentleHint());

        // Miss #2 on the same skill isolates it (per-skill streak >= 2)
        AdaptiveAnswerResponse resp2 = adaptiveQuizService.submitAnswer(student, 55, answer(502, "35", 9));
        assertTrue(resp2.isRemediationMode());
        assertEquals(AdaptiveQuizService.LEVEL_ISOLATE, resp2.getRemediationLevel());
        assertEquals(2, resp2.getConsecutiveMisses());
        assertEquals(301, session.getIsolatedSubtopicId());
        assertEquals(301, session.getLadderRootSubtopicId());

        // Next question locks onto the isolated skill instead of switching to reading
        when(questionRepository.findAdaptiveEligibleQuestionsByCourseId(10))
                .thenReturn(List.of(qMiss1, qMiss2, qDrill1, qDrill2, qOther));
        when(questionStatsRepository.findById(any())).thenReturn(Optional.empty());
        AdaptiveNextQuestionResponse isolatedNext = adaptiveQuizService.getNextQuestion(student, 55);
        assertEquals(AdaptiveQuizService.SOURCE_ISOLATION, isolatedNext.getSourceTag());
        assertTrue(Boolean.TRUE.equals(isolatedNext.getRemediationMode()));
        assertEquals(1, isolatedNext.getRemediationLevel());
        Question firstDrill = isolatedNext.getQuestionId() == 503 ? qDrill1 : qDrill2;
        Question secondDrill = firstDrill == qDrill1 ? qDrill2 : qDrill1;

        // 3.7: asking again before answering returns the same pending item and serves nothing new
        int servedBefore = session.getQuestionsServed();
        assertEquals(isolatedNext.getQuestionId(), adaptiveQuizService.getNextQuestion(student, 55).getQuestionId());
        assertEquals(servedBefore, session.getQuestionsServed());

        // 3.3: ONE correct answer no longer exits isolation (the old single-correct contract is inverted)
        gradeRight(firstDrill);
        AdaptiveAnswerResponse resp3 = adaptiveQuizService.submitAnswer(student, 55,
                answer(firstDrill.getId(), firstDrill.getCorrectAnswer(), 10));
        assertTrue(resp3.isRemediationMode(), "a single correct answer is not mastery");
        assertEquals(0, resp3.getConsecutiveMisses());

        // A second considered correct answer with theta above the -0.20 exit band leaves the ladder
        AdaptiveNextQuestionResponse second = adaptiveQuizService.getNextQuestion(student, 55);
        assertEquals(secondDrill.getId(), second.getQuestionId());
        gradeRight(secondDrill);
        AdaptiveAnswerResponse resp4 = adaptiveQuizService.submitAnswer(student, 55,
                answer(secondDrill.getId(), secondDrill.getCorrectAnswer(), 10));
        assertFalse(resp4.isRemediationMode());
        assertEquals(0, resp4.getRemediationLevel());
        assertNull(session.getIsolatedSubtopicId());
        assertFalse(session.getRemediationMode());

        // Complete session populates Parent summary
        when(masteryService.summarizeParentMastery(1, 10)).thenReturn(
                new MasteryService.ParentMasterySummary(List.of("Strong grasp of Silent E"), List.of("Practicing next: 2-Digit Subtraction")));
        AdaptiveSessionReportResponse report = adaptiveQuizService.completeSession(student, 55);
        assertEquals(List.of("Strong grasp of Silent E"), report.getStrengthsSummary());
        assertEquals(List.of("Practicing next: 2-Digit Subtraction"), report.getFocusGapsSummary());
        assertTrue(report.getDiagnosedMisconceptions().contains("SUBTRACTION_SMALLER_FROM_LARGER"));
    }

    static Question numerical(int id, String text, String answer, Subtopic skill) {
        Question q = new Question();
        q.setId(id);
        q.setQuestionType(QuestionType.NUMERICAL);
        q.setQuestionText(text);
        q.setCorrectAnswer(answer);
        q.setSubtopics(List.of(new QuestionSubtopic(q, skill, BigDecimal.ONE, "MANUAL")));
        return q;
    }

    static AdaptiveAnswerRequest answer(int questionId, String text, Integer seconds) {
        AdaptiveAnswerRequest req = new AdaptiveAnswerRequest();
        req.setQuestionId(questionId);
        req.setSubmittedAnswer(text);
        req.setResponseSeconds(seconds);
        return req;
    }

    private void gradeWrong(Question q, String submitted) {
        when(autoGradingService.evaluateQuestion(q, submitted)).thenReturn(
                new QuestionEvaluationResult(q.getId(), q.getQuestionType(), EvaluationStatus.INCORRECT,
                        BigDecimal.ZERO, BigDecimal.ONE, q.getCorrectAnswer(), submitted, null, "Try again", false));
    }

    private void gradeRight(Question q) {
        when(autoGradingService.evaluateQuestion(q, q.getCorrectAnswer())).thenReturn(
                new QuestionEvaluationResult(q.getId(), q.getQuestionType(), EvaluationStatus.CORRECT,
                        BigDecimal.ONE, BigDecimal.ONE, q.getCorrectAnswer(), q.getCorrectAnswer(), null, "Great!", false));
    }

    /**
     * Stands in for MasteryService's per-skill bookkeeping: careful misses extend the miss streak, any
     * correct answer extends the correct streak, and theta moves 0.1 per answer.
     */
    static class FakeSkills {
        final Map<Integer, double[]> state = new HashMap<>(); // theta, misses, correct
        final Map<Integer, String> lastTag = new HashMap<>();

        void set(int subtopicId, double theta) {
            state.computeIfAbsent(subtopicId, k -> new double[]{0, 0, 0})[0] = theta;
        }

        Map<Integer, MasteryService.SkillUpdate> record(org.mockito.invocation.InvocationOnMock inv) {
            Question q = inv.getArgument(1);
            boolean correct = ((BigDecimal) inv.getArgument(2)).doubleValue() >= 0.999;
            AttemptEvidence evidence = inv.getArgument(4);
            String tag = inv.getArgument(5);
            Map<Integer, MasteryService.SkillUpdate> out = new LinkedHashMap<>();
            for (QuestionSubtopic qs : q.getSubtopics() != null ? q.getSubtopics() : List.<QuestionSubtopic>of()) {
                int id = qs.getSubtopic().getId();
                double[] st = state.computeIfAbsent(id, k -> new double[]{0, 0, 0});
                String previous = lastTag.get(id);
                if (correct) {
                    st[0] += 0.1; st[1] = 0; st[2]++;
                } else {
                    st[0] -= 0.1; st[2] = 0;
                    if (evidence == AttemptEvidence.CAREFUL) {
                        st[1]++;
                        if (tag != null) lastTag.put(id, tag);
                    }
                }
                out.put(id, new MasteryService.SkillUpdate(id, st[0], (int) st[1], (int) st[2], previous));
            }
            return out;
        }
    }
}
