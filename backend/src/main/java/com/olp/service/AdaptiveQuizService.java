package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.dto.*;
import com.olp.entity.*;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class AdaptiveQuizService {

    public static final double P_STAR = 0.70;
    public static final double W_INFO = 1.00;
    public static final double W_REVIEW = 0.60;
    public static final double W_COVERAGE = 0.50;
    public static final double W_FRONTIER = 0.30;
    public static final double W_SEEN = 1.20;
    public static final double W_FATIGUE = 0.40;

    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    /** Stopped for the child's wellbeing (V20): no further questions or answers. */
    public static final String STATUS_PAUSED = "PAUSED";
    /** Longest believable answer time; anything else is treated as unknown. */
    static final int MAX_RESPONSE_SECONDS = 3600;

    private final AdaptiveQuizSessionRepository sessionRepository;
    private final AdaptiveServedQuestionRepository servedRepository;
    private final QuestionRepository questionRepository;
    private final QuestionStatsRepository questionStatsRepository;
    private final CourseRepository courseRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final QuizRepository quizRepository;
    private final QuizAttemptRepository quizAttemptRepository;
    private final QuizAttemptAnswerRepository quizAttemptAnswerRepository;
    private final AutoGradingService autoGradingService;
    private final MasteryService masteryService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private LlmOrchestrationService llmOrchestrationService;

    @Autowired(required = false)
    public void setLlmOrchestrationService(LlmOrchestrationService llmOrchestrationService) {
        this.llmOrchestrationService = llmOrchestrationService;
    }

    private AiGuardrailService aiGuardrailService;
    private ChildSafetyService childSafetyService;

    @Autowired(required = false)
    public void setAiGuardrailService(AiGuardrailService aiGuardrailService) {
        this.aiGuardrailService = aiGuardrailService;
    }

    @Autowired(required = false)
    public void setChildSafetyService(ChildSafetyService childSafetyService) {
        this.childSafetyService = childSafetyService;
    }

    private AiGuardrailService guardrail() {
        return aiGuardrailService != null ? aiGuardrailService : new AiGuardrailService();
    }

    public AdaptiveQuizService(
            AdaptiveQuizSessionRepository sessionRepository,
            AdaptiveServedQuestionRepository servedRepository,
            QuestionRepository questionRepository,
            QuestionStatsRepository questionStatsRepository,
            CourseRepository courseRepository,
            EnrollmentRepository enrollmentRepository,
            QuizRepository quizRepository,
            QuizAttemptRepository quizAttemptRepository,
            QuizAttemptAnswerRepository quizAttemptAnswerRepository,
            AutoGradingService autoGradingService,
            MasteryService masteryService) {
        this.sessionRepository = sessionRepository;
        this.servedRepository = servedRepository;
        this.questionRepository = questionRepository;
        this.questionStatsRepository = questionStatsRepository;
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.quizRepository = quizRepository;
        this.quizAttemptRepository = quizAttemptRepository;
        this.quizAttemptAnswerRepository = quizAttemptAnswerRepository;
        this.autoGradingService = autoGradingService != null ? autoGradingService : new AutoGradingService();
        this.masteryService = masteryService;
    }

    @Transactional
    public AdaptiveSessionResponse startSession(User student, Integer courseId, Integer targetLength) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found: " + courseId));
        if ("student".equalsIgnoreCase(student.getRole())
                && !enrollmentRepository.existsByStudentIdAndCourseId(student.getId(), courseId)) {
            throw new AccessDeniedException("Student must be enrolled in course " + courseId);
        }

        masteryService.seedColdStartMastery(student, course);

        Quiz practiceQuiz = quizRepository.findByCourseIdAndStatusOrderByCreatedAtDesc(courseId, QuizStatus.PUBLISHED)
                .stream().filter(q -> !Boolean.TRUE.equals(q.getIsExam())).findFirst()
                .orElseGet(() -> {
                    Quiz q = new Quiz();
                    q.setCourse(course);
                    q.setTitle("Adaptive Practice Session");
                    q.setStatus(QuizStatus.PUBLISHED);
                    q.setIsExam(false);
                    q.setMaxAttempts(9999);
                    return quizRepository.save(q);
                });

        int attemptNum = (int) quizAttemptRepository.countByQuizIdAndStudentId(practiceQuiz.getId(), student.getId()) + 1;
        QuizAttempt attempt = quizAttemptRepository.save(
                new QuizAttempt(practiceQuiz, student, attemptNum, LocalDateTime.now(), null));

        AdaptiveQuizSession session = new AdaptiveQuizSession();
        session.setAttempt(attempt);
        session.setStudent(student);
        session.setCourse(course);
        session.setTargetLength(targetLength != null && targetLength >= 1 ? targetLength : 10);
        session.setQuestionsServed(0);
        session.setStatus("IN_PROGRESS");
        session = sessionRepository.save(session);

        return toSessionResponse(session);
    }

    @Transactional
    public AdaptiveNextQuestionResponse getNextQuestion(User student, Integer sessionId) {
        AdaptiveQuizSession session = sessionRepository.findByIdAndStudentId(sessionId, student.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Adaptive session not found: " + sessionId));
        if (!"IN_PROGRESS".equals(session.getStatus())) {
            throw new IllegalStateException("Session is not IN_PROGRESS");
        }

        List<AdaptiveServedQuestion> history = servedRepository.findBySessionIdOrderByOrderIndex(sessionId);
        Set<Integer> servedIds = new HashSet<>();
        for (AdaptiveServedQuestion sq : history) {
            if (sq.getQuestion() != null) servedIds.add(sq.getQuestion().getId());
        }

        Integer lastDominantSubtopicId = getLastDominantSubtopicId(history);
        List<Question> allEligible = questionRepository.findAdaptiveEligibleQuestionsByCourseId(session.getCourse().getId());
        List<Question> candidates = allEligible.stream()
                .filter(q -> !servedIds.contains(q.getId()))
                .filter(q -> !Boolean.TRUE.equals(q.getRequiresManualGrading()))
                .toList();

        if (candidates.isEmpty()) {
            throw new ResourceNotFoundException("No remaining eligible adaptive questions in course");
        }

        boolean isolationActive = Boolean.TRUE.equals(session.getRemediationMode())
                && session.getIsolatedSubtopicId() != null;
        List<Question> isolatedCandidates = isolationActive
                ? candidates.stream().filter(q -> hasSubtopic(q, session.getIsolatedSubtopicId())).toList()
                : List.of();

        List<Question> pool;
        boolean usingIsolationPool = false;
        if (!isolatedCandidates.isEmpty()) {
            // Stage 3: Override diverseCandidates suppression to drill the isolated micro-skill
            pool = isolatedCandidates;
            usingIsolationPool = true;
        } else {
            List<Question> diverseCandidates = candidates.stream()
                    .filter(q -> lastDominantSubtopicId == null || !Objects.equals(lastDominantSubtopicId, getDominantSubtopicId(q)))
                    .toList();
            pool = diverseCandidates.isEmpty() ? candidates : diverseCandidates;
        }

        Map<Integer, StudentSubtopicMastery> masteryBySubtopic = new HashMap<>();
        for (StudentSubtopicMastery m : masteryService.getStudentMasteryForCourse(student.getId(), session.getCourse().getId())) {
            if (m.getSubtopic() != null) masteryBySubtopic.put(m.getSubtopic().getId(), m);
        }

        LocalDateTime now = LocalDateTime.now();
        List<ScoredCandidate> stage1 = pool.stream()
                .map(q -> scoreCandidate(q, masteryBySubtopic, now, history))
                .sorted(Comparator.comparingDouble((ScoredCandidate sc) -> sc.stage1Score).reversed())
                .limit(pool.size() >= 150 ? 100 : pool.size())
                .toList();

        ScoredCandidate best = stage1.stream()
                .max(Comparator.comparingDouble(sc -> sc.finalScore))
                .orElseThrow();

        String resolvedSourceTag = usingIsolationPool ? "REMEDIATION_ISOLATION" : best.sourceTag;

        int orderIndex = history.size() + 1;
        AdaptiveServedQuestion served = new AdaptiveServedQuestion();
        served.setSession(session);
        served.setQuestion(best.question);
        served.setOrderIndex(orderIndex);
        served.setPredictedPCorrect(BigDecimal.valueOf(best.pCorrect).setScale(4, RoundingMode.HALF_UP));
        served.setFinalScore(BigDecimal.valueOf(best.finalScore).setScale(4, RoundingMode.HALF_UP));
        served.setScoreBreakdown(toJson(best.breakdown));
        served.setSourceTag(resolvedSourceTag);
        served.setRemediationMode(usingIsolationPool);
        if (usingIsolationPool) {
            served.setIsolatedConcept(session.getIsolatedConcept());
        }
        servedRepository.save(served);

        session.setQuestionsServed(orderIndex);
        sessionRepository.save(session);

        AdaptiveNextQuestionResponse res = new AdaptiveNextQuestionResponse();
        res.setSessionId(sessionId);
        res.setQuestionId(best.question.getId());
        res.setOrderIndex(orderIndex);
        res.setQuestionText(best.question.getQuestionText());
        res.setQuestionType(best.question.getQuestionType().name());
        res.setOptionsJson(best.question.getOptionsJson());
        res.setPredictedCorrectProbability(served.getPredictedPCorrect());
        res.setSourceTag(resolvedSourceTag);
        res.setRemediationMode(usingIsolationPool);
        res.setIsolatedConcept(usingIsolationPool ? session.getIsolatedConcept() : null);
        res.setSubtopicNames(best.question.getSubtopics() != null
                ? best.question.getSubtopics().stream().map(qs -> qs.getSubtopic().getName()).toList()
                : List.of());
        return res;
    }

    @Transactional
    public AdaptiveAnswerResponse submitAnswer(User student, Integer sessionId, AdaptiveAnswerRequest req) {
        AdaptiveQuizSession session = sessionRepository.findByIdAndStudentId(sessionId, student.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Adaptive session not found: " + sessionId));
        if (!STATUS_IN_PROGRESS.equals(session.getStatus())) {
            // Includes PAUSED: once a session stops for the child's wellbeing, nothing more is graded.
            throw new IllegalStateException("Session is not IN_PROGRESS");
        }
        Question question = questionRepository.findById(req.getQuestionId())
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + req.getQuestionId()));
        AdaptiveServedQuestion servedRecord = findServedRecord(sessionId, question.getId());

        // Stage 0: screen the child's words before grading. Welfare and privacy come before scoring.
        List<String> knownNames = knownNamesFor(session, student);
        AiGuardrailService.GuardrailCheckResult screen = guardrail().guardAndScrubInput(
                req.getSubmittedAnswer(), knownNames, true, true, question.getQuestionText(), question.getCorrectAnswer());
        if (screen.blocked()) {
            return respondToBlockedInput(session, question, servedRecord, screen);
        }
        if (screen.personalInfoDisclosed()) {
            recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_PERSONAL_INFO);
        }
        // Graded on what the child wrote; persisted only in scrubbed form.
        String storedAnswer = screen.sanitizedText();
        Integer responseSeconds = sanitizeResponseSeconds(req.getResponseSeconds());

        QuestionEvaluationResult eval = autoGradingService.evaluateQuestion(question, req.getSubmittedAnswer());
        BigDecimal maxMarks = eval.getMaxMarks() != null && eval.getMaxMarks().compareTo(BigDecimal.ZERO) > 0
                ? eval.getMaxMarks() : BigDecimal.ONE;
        BigDecimal awarded = eval.getAwardedMarks() != null ? eval.getAwardedMarks() : BigDecimal.ZERO;
        BigDecimal outcomeFraction = awarded.divide(maxMarks, 4, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO).min(BigDecimal.ONE);

        if (session.getAttempt() != null) {
            quizAttemptAnswerRepository.save(new QuizAttemptAnswer(
                    session.getAttempt(), question, storedAnswer,
                    awarded, maxMarks, eval.getStatus(), eval.getFeedback(), LocalDateTime.now()));
        }
        if (servedRecord != null) {
            servedRecord.setSubmittedAnswer(storedAnswer);
            servedRecord.setOutcomeFraction(outcomeFraction);
            servedRecord.setResponseSeconds(responseSeconds);
            servedRecord.setAnsweredAt(LocalDateTime.now());
        }

        // Stage 1: IRT/ELO Mastery Update
        masteryService.recordOutcome(student, question, outcomeFraction, responseSeconds);

        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus(eval.getStatus().name());
        res.setAwardedMarks(awarded);
        res.setMaxMarks(maxMarks);
        res.setCorrectAnswer(eval.getCorrectAnswer());
        res.setFeedback(eval.getFeedback());

        Integer dominantSubtopicId = getDominantSubtopicId(question);
        String dominantSubtopicName = getDominantSubtopicName(question);

        if (outcomeFraction.doubleValue() < 0.999) {
            int misses = (session.getConsecutiveMisses() != null ? session.getConsecutiveMisses() : 0) + 1;
            session.setConsecutiveMisses(misses);

            // Stage 2: Deterministic + AI Misconception Diagnosis
            LlmOrchestrationService.DiagnosticResult diag = diagnoseMistake(
                    question.getQuestionText(), req.getSubmittedAnswer(),
                    eval.getCorrectAnswer(), dominantSubtopicName, ageBandFor(session), knownNames);
            if (diag.pauseSession()) {
                // ai-service raised distress our own screen did not: stop here all the same.
                recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS);
                session.setStatus(STATUS_PAUSED);
                sessionRepository.save(session);
                if (servedRecord != null) servedRepository.save(servedRecord);
                res.setGuardrailBlocked(true);
                res.setGuardrailReason(diag.reasonCode());
                res.setGentleHint(diag.gentleHint());
                res.setSessionPaused(true);
                res.setSessionCompleted(false);
                res.setRemediationMode(Boolean.TRUE.equals(session.getRemediationMode()));
                res.setConsecutiveMisses(session.getConsecutiveMisses());
                return res;
            }

            boolean lowMastery = isSubtopicLowMastery(student.getId(), session.getCourse().getId(), dominantSubtopicId);
            if ((misses >= 2 || lowMastery) && dominantSubtopicId != null) {
                // Stage 3: Activate Subtopic-Isolation Mode
                session.setRemediationMode(Boolean.TRUE);
                session.setIsolatedSubtopicId(dominantSubtopicId);
                String conceptLabel = (diag.isolatedMicroSkill() != null && !diag.isolatedMicroSkill().isBlank())
                        ? diag.isolatedMicroSkill()
                        : dominantSubtopicName;
                session.setIsolatedConcept(conceptLabel);
            }

            if (servedRecord != null) {
                servedRecord.setMisconceptionTag(diag.misconceptionTag());
                servedRecord.setDiagnosedReason(diag.whyItHappened());
                servedRecord.setIsolatedConcept(session.getIsolatedConcept() != null
                        ? session.getIsolatedConcept()
                        : diag.isolatedMicroSkill());
                servedRecord.setGentleHint(diag.gentleHint());
                servedRecord.setRemediationMode(Boolean.TRUE.equals(session.getRemediationMode()));
                servedRepository.save(servedRecord);
            }

            res.setMisconceptionTag(diag.misconceptionTag());
            // diag.whyItHappened() is parent-facing (stored on the served item above), never sent to the child.
            res.setIsolatedConcept(session.getIsolatedConcept() != null
                    ? session.getIsolatedConcept()
                    : diag.isolatedMicroSkill());
            res.setGentleHint(diag.gentleHint());
            res.setGuardrailBlocked(diag.blocked());
            if (diag.blocked()) res.setGuardrailReason(diag.reasonCode());
        } else {
            if (servedRecord != null) servedRepository.save(servedRecord);
            session.setConsecutiveMisses(0);
            if (Boolean.TRUE.equals(session.getRemediationMode())) {
                Integer isolatedId = session.getIsolatedSubtopicId();
                boolean stillWeak = isolatedId != null && isSubtopicLowMastery(student.getId(), session.getCourse().getId(), isolatedId);
                if (!stillWeak || Objects.equals(dominantSubtopicId, isolatedId)) {
                    session.setRemediationMode(Boolean.FALSE);
                    session.setIsolatedSubtopicId(null);
                    session.setIsolatedConcept(null);
                }
            }
        }

        boolean done = session.getQuestionsServed() >= session.getTargetLength();
        if (done) {
            finalizeSessionAndAttempt(session);
        } else {
            sessionRepository.save(session);
        }

        res.setSessionCompleted(done);
        res.setRemediationMode(Boolean.TRUE.equals(session.getRemediationMode()));
        res.setConsecutiveMisses(session.getConsecutiveMisses());
        return res;
    }

    @Transactional
    public AdaptiveSessionReportResponse completeSession(User student, Integer sessionId) {
        AdaptiveQuizSession session = sessionRepository.findByIdAndStudentId(sessionId, student.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Adaptive session not found: " + sessionId));
        finalizeSessionAndAttempt(session);

        MasteryService.ParentMasterySummary parentSummary = masteryService.summarizeParentMastery(
                student.getId(), session.getCourse().getId());
        List<String> misconceptions = servedRepository.findBySessionIdOrderByOrderIndex(sessionId).stream()
                .map(AdaptiveServedQuestion::getMisconceptionTag)
                .filter(tag -> tag != null && !tag.isBlank())
                .distinct()
                .toList();

        AdaptiveSessionReportResponse report = new AdaptiveSessionReportResponse();
        report.setSessionId(sessionId);
        report.setCourseId(session.getCourse().getId());
        report.setStatus(session.getStatus());
        report.setQuestionsServed(session.getQuestionsServed());
        report.setMasteryMap(getStudentMastery(student, session.getCourse().getId()));
        report.setStrengthsSummary(parentSummary != null ? parentSummary.strengths() : List.of());
        report.setFocusGapsSummary(parentSummary != null ? parentSummary.focusGaps() : List.of());
        report.setDiagnosedMisconceptions(misconceptions);
        return report;
    }

    private void finalizeSessionAndAttempt(AdaptiveQuizSession session) {
        session.setStatus("COMPLETED");
        sessionRepository.save(session);

        QuizAttempt attempt = session.getAttempt();
        if (attempt != null) {
            List<QuizAttemptAnswer> answers = quizAttemptAnswerRepository.findByAttemptId(attempt.getId());
            BigDecimal totalAwarded = answers != null
                    ? answers.stream()
                        .map(a -> a.getAwardedMarks() != null ? a.getAwardedMarks() : BigDecimal.ZERO)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : BigDecimal.ZERO;
            attempt.setStatus(QuizAttemptStatus.SUBMITTED);
            if (attempt.getSubmittedAt() == null) {
                attempt.setSubmittedAt(LocalDateTime.now());
            }
            attempt.setObtainedMarks(totalAwarded);
            quizAttemptRepository.save(attempt);
        }
    }

    @Transactional(readOnly = true)
    public List<SubtopicMasteryDto> getStudentMastery(User student, Integer courseId) {
        LocalDateTime now = LocalDateTime.now();
        return masteryService.getStudentMasteryForCourse(student.getId(), courseId).stream().map(m -> {
            SubtopicMasteryDto dto = new SubtopicMasteryDto();
            dto.setSubtopicId(m.getSubtopic().getId());
            dto.setName(m.getSubtopic().getName());
            dto.setSlug(m.getSubtopic().getSlug());
            dto.setTheta(m.getTheta());
            dto.setAttempts(m.getAttempts());
            dto.setCorrectCount(m.getCorrectCount());
            dto.setHalfLifeDays(m.getHalfLifeDays());
            dto.setRecallProbability(Math.round(masteryService.computeRecallProbability(m, now) * 1000.0) / 1000.0);
            return dto;
        }).toList();
    }

    private ScoredCandidate scoreCandidate(
            Question q, Map<Integer, StudentSubtopicMastery> masteryMap, LocalDateTime now, List<AdaptiveServedQuestion> history) {
        List<QuestionSubtopic> tags = q.getSubtopics() != null ? q.getSubtopics() : List.of();
        double beta = questionStatsRepository.findById(q.getId())
                .map(s -> s.getEloDifficulty().doubleValue())
                .orElseGet(() -> MasteryService.difficultyPrior(q.getDifficulty()));

        double wSum = 0.0, tSum = 0.0, maxUrgency = 0.0, untestedMass = 0.0;
        for (QuestionSubtopic qs : tags) {
            if (qs.getSubtopic() == null) continue;
            double w = qs.getWeight() != null ? qs.getWeight().doubleValue() : 1.0;
            StudentSubtopicMastery m = masteryMap.get(qs.getSubtopic().getId());
            double theta = m != null ? m.getTheta().doubleValue() : 0.0;
            int attempts = m != null ? m.getAttempts() : 0;
            double recall = m != null ? masteryService.computeRecallProbability(m, now) : 0.5;
            tSum += w * theta;
            wSum += w;
            maxUrgency = Math.max(maxUrgency, 1.0 - recall);
            if (attempts == 0) untestedMass += w;
        }
        double thetaEff = wSum > 0 ? tSum / wSum : 0.0;
        double pCorrect = MasteryService.sigmoid(thetaEff - beta);
        double infoGain = 1.0 - Math.abs(pCorrect - P_STAR);
        double coverage = wSum > 0 ? untestedMass / wSum : (history.isEmpty() ? 1.0 : 0.5);

        double stage1 = -Math.abs(thetaEff - beta);
        double finalScore = W_INFO * infoGain + W_REVIEW * maxUrgency + W_COVERAGE * coverage;
        String sourceTag = untestedMass > 0 ? "EXPLORATION" : (maxUrgency > 0.4 ? "DUE_REVIEW" : "WEAK_TAGS");

        Map<String, Object> breakdown = Map.of(
                "thetaEff", round4(thetaEff), "beta", round4(beta), "pCorrect", round4(pCorrect),
                "infoGain", round4(infoGain), "reviewUrgency", round4(maxUrgency), "coverage", round4(coverage),
                "finalScore", round4(finalScore));
        return new ScoredCandidate(q, pCorrect, stage1, finalScore, sourceTag, breakdown);
    }

    private Integer getDominantSubtopicId(Question q) {
        if (q == null || q.getSubtopics() == null || q.getSubtopics().isEmpty()) return null;
        return q.getSubtopics().stream()
                .filter(qs -> qs.getSubtopic() != null)
                .max(Comparator.comparing(qs -> qs.getWeight() != null ? qs.getWeight() : BigDecimal.ZERO))
                .map(qs -> qs.getSubtopic().getId()).orElse(null);
    }

    private String getDominantSubtopicName(Question q) {
        if (q == null || q.getSubtopics() == null || q.getSubtopics().isEmpty()) return "";
        return q.getSubtopics().stream()
                .filter(qs -> qs.getSubtopic() != null)
                .max(Comparator.comparing(qs -> qs.getWeight() != null ? qs.getWeight() : BigDecimal.ZERO))
                .map(qs -> qs.getSubtopic().getName()).orElse("");
    }

    private boolean hasSubtopic(Question q, Integer subtopicId) {
        if (q == null || subtopicId == null || q.getSubtopics() == null) return false;
        return q.getSubtopics().stream()
                .anyMatch(qs -> qs.getSubtopic() != null && Objects.equals(qs.getSubtopic().getId(), subtopicId));
    }

    private boolean isSubtopicLowMastery(Integer studentId, Integer courseId, Integer subtopicId) {
        if (studentId == null || courseId == null || subtopicId == null) return false;
        return masteryService.getStudentMasteryForCourse(studentId, courseId).stream()
                .filter(m -> m.getSubtopic() != null && Objects.equals(m.getSubtopic().getId(), subtopicId))
                .anyMatch(masteryService::shouldIsolateSubtopic);
    }

    private AdaptiveServedQuestion findServedRecord(Integer sessionId, Integer questionId) {
        List<AdaptiveServedQuestion> history = servedRepository.findBySessionIdOrderByOrderIndex(sessionId);
        if (history == null) return null;
        for (int i = history.size() - 1; i >= 0; i--) {
            AdaptiveServedQuestion sq = history.get(i);
            if (sq.getQuestion() != null && Objects.equals(sq.getQuestion().getId(), questionId)) {
                return sq;
            }
        }
        return null;
    }

    private LlmOrchestrationService.DiagnosticResult diagnoseMistake(
            String questionText, String submittedAnswer, String correctAnswer, String skillName,
            String ageBand, List<String> knownNames) {
        if (llmOrchestrationService != null) {
            return llmOrchestrationService.diagnoseAdaptiveMistake(
                    questionText, submittedAnswer, correctAnswer, skillName, ageBand, knownNames);
        }
        LlmOrchestrationService localDiag = new LlmOrchestrationService(null, null, null, objectMapper);
        localDiag.setAiGuardrailService(guardrail());
        return localDiag.diagnoseAdaptiveMistake(
                questionText, submittedAnswer, correctAnswer, skillName, ageBand, knownNames);
    }

    /**
     * Input that was blocked before grading. Distress pauses the session; unsafe or injected text is redirected.
     * Either way nothing is graded, mastery is untouched, the answer key is not revealed and the child's words
     * are not stored.
     */
    private AdaptiveAnswerResponse respondToBlockedInput(AdaptiveQuizSession session, Question question,
                                                         AdaptiveServedQuestion servedRecord,
                                                         AiGuardrailService.GuardrailCheckResult screen) {
        String category = ChildSafetyService.categoryForGuardrailReason(screen.reasonCode());
        if (category != null) {
            recordSafetyEvent(session, category);
        }
        if (servedRecord != null) {
            servedRecord.setAnsweredAt(LocalDateTime.now());
            servedRepository.save(servedRecord);
        }
        boolean done = false;
        if (screen.pauseSession()) {
            session.setStatus(STATUS_PAUSED);
            sessionRepository.save(session);
        } else {
            done = session.getQuestionsServed() >= session.getTargetLength();
            if (done) finalizeSessionAndAttempt(session); else sessionRepository.save(session);
        }

        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus("NOT_EVALUATED");
        res.setGuardrailBlocked(true);
        res.setGuardrailReason(screen.reasonCode());
        res.setGentleHint(screen.safeMessage());
        res.setSessionPaused(screen.pauseSession());
        res.setSessionCompleted(done);
        res.setRemediationMode(Boolean.TRUE.equals(session.getRemediationMode()));
        res.setConsecutiveMisses(session.getConsecutiveMisses());
        return res;
    }

    private void recordSafetyEvent(AdaptiveQuizSession session, String category) {
        if (childSafetyService != null && session.getChildProfile() != null) {
            childSafetyService.record(session.getChildProfile(), session, category);
        }
    }

    /** Names to keep out of AI prompts: the child's nickname, or a legacy student's name. */
    private static List<String> knownNamesFor(AdaptiveQuizSession session, User student) {
        if (session.getChildProfile() != null && session.getChildProfile().getNickname() != null) {
            return List.of(session.getChildProfile().getNickname());
        }
        return (student != null && student.getName() != null && !student.getName().isBlank())
                ? List.of(student.getName()) : List.of();
    }

    private static String ageBandFor(AdaptiveQuizSession session) {
        return session.getChildProfile() != null
                ? AiGuardrailService.normalizeAgeBand(session.getChildProfile().getAgeBand())
                : AiGuardrailService.DEFAULT_AGE_BAND;
    }

    static Integer sanitizeResponseSeconds(Integer seconds) {
        return (seconds != null && seconds >= 0 && seconds <= MAX_RESPONSE_SECONDS) ? seconds : null;
    }

    private Integer getLastDominantSubtopicId(List<AdaptiveServedQuestion> history) {
        if (history == null || history.isEmpty()) return null;
        return getDominantSubtopicId(history.get(history.size() - 1).getQuestion());
    }

    private AdaptiveSessionResponse toSessionResponse(AdaptiveQuizSession s) {
        AdaptiveSessionResponse res = new AdaptiveSessionResponse();
        res.setSessionId(s.getId());
        res.setAttemptId(s.getAttempt().getId());
        res.setCourseId(s.getCourse().getId());
        res.setTargetLength(s.getTargetLength());
        res.setQuestionsServed(s.getQuestionsServed());
        res.setStatus(s.getStatus());
        return res;
    }

    private String toJson(Map<String, Object> map) {
        try { return objectMapper.writeValueAsString(map); } catch (Exception e) { return "{}"; }
    }

    private double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private record ScoredCandidate(Question question, double pCorrect, double stage1Score, double finalScore, String sourceTag, Map<String, Object> breakdown) {}
}
