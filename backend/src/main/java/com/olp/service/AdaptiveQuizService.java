package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.config.K3TuningProperties;
import com.olp.dto.*;
import com.olp.entity.*;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import com.olp.security.ChildPrincipal;
import com.olp.service.MasteryService.Learner;
import com.olp.service.MasteryService.SkillUpdate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Adaptive practice engine (Phase 3.5 Step 3).
 *
 * <p>Item selection targets a band-conditioned success probability with an asymmetric information gain
 * (3.1). Isolation is triggered per skill on evidence (3.2) and left only on a mastery-gated streak with
 * hysteresis (3.3). Every answer is classified by latency before it moves θ (3.4). A skill that keeps
 * failing walks down the remediation ladder (3.6): isolate, step down to a prerequisite, then a concrete
 * manipulative scaffold. Sessions are optimistically locked and serve one unanswered item at a time (3.7).
 */
@Service
public class AdaptiveQuizService {

    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    /** Stopped for the child's wellbeing (V20): no further questions or answers. */
    public static final String STATUS_PAUSED = "PAUSED";
    public static final String STATUS_COMPLETED = "COMPLETED";

    public static final int LEVEL_FRONTIER = 0;
    public static final int LEVEL_ISOLATE = 1;
    public static final int LEVEL_PREREQUISITE = 2;
    public static final int LEVEL_SCAFFOLD = 3;

    public static final String SOURCE_ISOLATION = "REMEDIATION_ISOLATION";
    public static final String SOURCE_PREREQUISITE = "REMEDIATION_PREREQUISITE";
    public static final String SOURCE_SCAFFOLD = "REMEDIATION_SCAFFOLD";
    public static final String SOURCE_CONFIDENCE_RESTORE = "CONFIDENCE_RESTORE";

    public static final String REST_MESSAGE = "You worked really hard today! Let's take a little break and play again later.";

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

    private LlmOrchestrationService llmOrchestrationService;
    private AiGuardrailService aiGuardrailService;
    private ChildSafetyService childSafetyService;
    private ChildProfileRepository childProfileRepository;
    private SubtopicCooccurrenceRepository cooccurrenceRepository;
    private AiTokenUsageRepository aiTokenUsageRepository;
    private K3TuningProperties tuning = new K3TuningProperties();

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

    @Autowired(required = false)
    public void setLlmOrchestrationService(LlmOrchestrationService llmOrchestrationService) {
        this.llmOrchestrationService = llmOrchestrationService;
    }

    @Autowired(required = false)
    public void setAiTokenUsageRepository(AiTokenUsageRepository aiTokenUsageRepository) {
        this.aiTokenUsageRepository = aiTokenUsageRepository;
    }

    @Autowired(required = false)
    public void setAiGuardrailService(AiGuardrailService aiGuardrailService) {
        this.aiGuardrailService = aiGuardrailService;
    }

    @Autowired(required = false)
    public void setChildSafetyService(ChildSafetyService childSafetyService) {
        this.childSafetyService = childSafetyService;
    }

    @Autowired(required = false)
    public void setChildProfileRepository(ChildProfileRepository childProfileRepository) {
        this.childProfileRepository = childProfileRepository;
    }

    @Autowired(required = false)
    public void setCooccurrenceRepository(SubtopicCooccurrenceRepository cooccurrenceRepository) {
        this.cooccurrenceRepository = cooccurrenceRepository;
    }

    @Autowired(required = false)
    public void setTuning(K3TuningProperties tuning) {
        if (tuning != null) this.tuning = tuning;
    }

    private AiGuardrailService guardrail() {
        return aiGuardrailService != null ? aiGuardrailService : new AiGuardrailService();
    }

    // =============================================================================================
    // Legacy LMS student entry points
    // =============================================================================================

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
        session.setTargetLength(normalizeLength(targetLength));
        session.setQuestionsServed(0);
        session.setStatus(STATUS_IN_PROGRESS);
        return toSessionResponse(sessionRepository.save(session));
    }

    @Transactional
    public AdaptiveNextQuestionResponse getNextQuestion(User student, Integer sessionId) {
        return nextQuestion(loadStudentSession(student, sessionId));
    }

    @Transactional
    public AdaptiveAnswerResponse submitAnswer(User student, Integer sessionId, AdaptiveAnswerRequest req) {
        AdaptiveQuizSession session = loadStudentSession(student, sessionId);
        return answer(session, req, knownNamesFor(session, student));
    }

    @Transactional
    public AdaptiveSessionReportResponse completeSession(User student, Integer sessionId) {
        return report(loadStudentSession(student, sessionId));
    }

    @Transactional
    public AdaptiveProbeResponse answerProbe(User student, Integer sessionId, AdaptiveProbeAnswerRequest req) {
        AdaptiveQuizSession session = loadStudentSession(student, sessionId);
        return probe(session, req, knownNamesFor(session, student));
    }

    @Transactional(readOnly = true)
    public List<SubtopicMasteryDto> getStudentMastery(User student, Integer courseId) {
        return toMasteryDtos(masteryService.getStudentMasteryForCourse(student.getId(), courseId));
    }

    // =============================================================================================
    // Option B child entry points (/api/slate)
    // =============================================================================================

    /** A child starts practice on a K-3 curriculum course. No LMS quiz attempt is created (V19). */
    @Transactional
    public AdaptiveSessionResponse startChildSession(ChildPrincipal principal, Integer courseId, Integer targetLength) {
        ChildProfile child = loadChild(principal);
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found: " + courseId));
        if (!masteryService.isK3Curriculum(courseId)) {
            throw new AccessDeniedException("This course is not part of the MySlate K-3 curriculum");
        }
        masteryService.seedColdStartMastery(Learner.child(child), course);

        AdaptiveQuizSession session = new AdaptiveQuizSession();
        session.setChildProfile(child);
        session.setCourse(course);
        session.setTargetLength(normalizeLength(targetLength));
        session.setQuestionsServed(0);
        session.setStatus(STATUS_IN_PROGRESS);
        return toSessionResponse(sessionRepository.save(session));
    }

    @Transactional
    public AdaptiveNextQuestionResponse getNextQuestionForChild(ChildPrincipal principal, Integer sessionId) {
        return nextQuestion(loadChildSession(principal, sessionId));
    }

    @Transactional
    public AdaptiveAnswerResponse submitAnswerForChild(ChildPrincipal principal, Integer sessionId, AdaptiveAnswerRequest req) {
        AdaptiveQuizSession session = loadChildSession(principal, sessionId);
        return answer(session, req, knownNamesFor(session, null));
    }

    @Transactional
    public AdaptiveProbeResponse answerProbeForChild(ChildPrincipal principal, Integer sessionId, AdaptiveProbeAnswerRequest req) {
        AdaptiveQuizSession session = loadChildSession(principal, sessionId);
        return probe(session, req, knownNamesFor(session, null));
    }

    @Transactional
    public AdaptiveSessionReportResponse completeChildSession(ChildPrincipal principal, Integer sessionId) {
        return report(loadChildSession(principal, sessionId));
    }

    // =============================================================================================
    // Serving
    // =============================================================================================

    private AdaptiveNextQuestionResponse nextQuestion(AdaptiveQuizSession session) {
        requireInProgress(session);
        List<AdaptiveServedQuestion> history = historyOf(session);

        // 3.7: one unanswered item at a time. A repeated "next" returns the pending item instead of
        // serving another, so a double tap can no longer inflate questions_served and end the session early.
        AdaptiveServedQuestion last = history.isEmpty() ? null : history.get(history.size() - 1);
        if (last != null && last.getAnsweredAt() == null && last.getQuestion() != null) {
            return toNextResponse(session, last);
        }

        Set<Integer> servedIds = new HashSet<>();
        for (AdaptiveServedQuestion sq : history) {
            if (sq.getQuestion() != null) servedIds.add(sq.getQuestion().getId());
        }
        List<Question> candidates = questionRepository.findAdaptiveEligibleQuestionsByCourseId(session.getCourse().getId())
                .stream()
                .filter(q -> !servedIds.contains(q.getId()))
                .filter(q -> !Boolean.TRUE.equals(q.getRequiresManualGrading()))
                .toList();
        if (candidates.isEmpty()) {
            throw new ResourceNotFoundException("No remaining eligible adaptive questions in course");
        }

        Map<Integer, StudentSubtopicMastery> mastery = masteryBySubtopic(session);
        Selection selection = select(session, history, candidates, mastery, Learner.of(session).ageBand(), LocalDateTime.now());

        AdaptiveServedQuestion served = new AdaptiveServedQuestion();
        served.setSession(session);
        served.setQuestion(selection.candidate.question);
        served.setOrderIndex(history.size() + 1);
        served.setPredictedPCorrect(BigDecimal.valueOf(selection.candidate.pCorrect).setScale(4, RoundingMode.HALF_UP));
        served.setFinalScore(BigDecimal.valueOf(selection.candidate.finalScore).setScale(4, RoundingMode.HALF_UP));
        served.setScoreBreakdown(toJson(selection.candidate.breakdown));
        served.setSourceTag(selection.sourceTag);
        served.setRemediationMode(selection.ladderItem);
        if (selection.ladderItem) {
            served.setIsolatedConcept(session.getIsolatedConcept());
        }
        servedRepository.save(served);

        if (selection.countsTowardLength) {
            session.setQuestionsServed(intOf(session.getQuestionsServed()) + 1);
        }
        sessionRepository.save(session);
        return toNextResponse(session, served);
    }

    /** Picks the next item: confidence restore, then the ladder's drill target, then the frontier. */
    private Selection select(AdaptiveQuizSession session, List<AdaptiveServedQuestion> history, List<Question> candidates,
                             Map<Integer, StudentSubtopicMastery> mastery, String band, LocalDateTime now) {
        normalizeLadder(session);

        if (level(session) >= LEVEL_ISOLATE && confidenceRestoreDue(history)) {
            Integer strongest = strongestSkill(mastery, session);
            if (strongest != null) {
                Optional<ScoredCandidate> easy = candidates.stream()
                        .filter(q -> Objects.equals(getDominantSubtopicId(q), strongest))
                        .map(q -> scoreCandidate(q, mastery, now, history, band))
                        .filter(sc -> sc.pCorrect >= tuning.getConfidenceRestoreMinP())
                        .max(Comparator.comparingDouble(sc -> sc.finalScore));
                if (easy.isPresent()) {
                    return new Selection(easy.get(), SOURCE_CONFIDENCE_RESTORE, false, false);
                }
            }
        }

        // 3.6: an exhausted drill pool is an explicit ladder transition, never a silent fallback that
        // leaves remediation_mode TRUE in the row while telling the client it is off.
        while (level(session) >= LEVEL_ISOLATE) {
            Integer target = session.getIsolatedSubtopicId();
            List<ScoredCandidate> pool = candidates.stream()
                    .filter(q -> hasSubtopic(q, target))
                    .map(q -> scoreCandidate(q, mastery, now, history, band))
                    .toList();
            if (!pool.isEmpty()) {
                int level = level(session);
                if (level == LEVEL_SCAFFOLD) {
                    // The most approachable item, presented as a manipulative task.
                    ScoredCandidate easiest = pool.stream().max(Comparator.comparingDouble(sc -> sc.pCorrect)).orElseThrow();
                    return new Selection(easiest, SOURCE_SCAFFOLD, true, true);
                }
                ScoredCandidate best = pool.stream().max(Comparator.comparingDouble(sc -> sc.finalScore)).orElseThrow();
                return new Selection(best, level == LEVEL_PREREQUISITE ? SOURCE_PREREQUISITE : SOURCE_ISOLATION, true, true);
            }
            stepDown(session, mastery);
        }

        Integer lastDominant = history.isEmpty() ? null : getDominantSubtopicId(history.get(history.size() - 1).getQuestion());
        List<Question> diverse = candidates.stream()
                .filter(q -> lastDominant == null || !Objects.equals(lastDominant, getDominantSubtopicId(q)))
                .toList();
        List<Question> pool = diverse.isEmpty() ? candidates : diverse;
        ScoredCandidate best = pool.stream()
                .map(q -> scoreCandidate(q, mastery, now, history, band))
                .max(Comparator.comparingDouble(sc -> sc.finalScore))
                .orElseThrow();
        return new Selection(best, best.sourceTag, true, false);
    }

    /**
     * 3.1: p = σ(θ_eff − β), scored against the band's target P* with an asymmetric penalty: an item that
     * is too easy wastes a child's attention faster than one that is a little too hard.
     */
    private ScoredCandidate scoreCandidate(Question q, Map<Integer, StudentSubtopicMastery> masteryMap, LocalDateTime now,
                                           List<AdaptiveServedQuestion> history, String band) {
        List<QuestionSubtopic> tags = q.getSubtopics() != null ? q.getSubtopics() : List.of();
        double beta = questionStatsRepository.findById(q.getId())
                .map(s -> s.getEloDifficulty().doubleValue())
                .orElseGet(() -> MasteryService.difficultyPrior(q.getDifficulty()));

        double wSum = 0.0, tSum = 0.0, maxUrgency = 0.0, untestedMass = 0.0;
        for (QuestionSubtopic qs : tags) {
            if (qs.getSubtopic() == null) continue;
            double w = qs.getWeight() != null ? qs.getWeight().doubleValue() : 1.0;
            StudentSubtopicMastery m = masteryMap.get(qs.getSubtopic().getId());
            double theta = m != null && m.getTheta() != null
                    ? m.getTheta().doubleValue()
                    : tuning.initialTheta(band, qs.getSubtopic().getBand());
            int attempts = m != null && m.getAttempts() != null ? m.getAttempts() : 0;
            double recall = m != null ? masteryService.computeRecallProbability(m, now) : 0.5;
            tSum += w * theta;
            wSum += w;
            maxUrgency = Math.max(maxUrgency, 1.0 - recall);
            if (attempts == 0) untestedMass += w;
        }
        double thetaEff = wSum > 0 ? tSum / wSum : 0.0;
        double pCorrect = MasteryService.sigmoid(thetaEff - beta);
        double target = tuning.targetP(band);
        double infoGain = tuning.infoGain(pCorrect, target);
        double coverage = wSum > 0 ? untestedMass / wSum : (history.isEmpty() ? 1.0 : 0.5);

        double finalScore = tuning.getWeightInfo() * infoGain + tuning.getWeightReview() * maxUrgency
                + tuning.getWeightCoverage() * coverage;
        String sourceTag = untestedMass > 0 ? "EXPLORATION" : (maxUrgency > 0.4 ? "DUE_REVIEW" : "WEAK_TAGS");

        Map<String, Object> breakdown = new LinkedHashMap<>();
        breakdown.put("thetaEff", round4(thetaEff));
        breakdown.put("beta", round4(beta));
        breakdown.put("pCorrect", round4(pCorrect));
        breakdown.put("targetP", round4(target));
        breakdown.put("infoGain", round4(infoGain));
        breakdown.put("reviewUrgency", round4(maxUrgency));
        breakdown.put("coverage", round4(coverage));
        breakdown.put("finalScore", round4(finalScore));
        return new ScoredCandidate(q, pCorrect, finalScore, sourceTag, breakdown);
    }

    // =============================================================================================
    // Answering
    // =============================================================================================

    private AdaptiveAnswerResponse answer(AdaptiveQuizSession session, AdaptiveAnswerRequest req, List<String> knownNames) {
        // Includes PAUSED: once a session stops for the child's wellbeing, nothing more is graded.
        requireInProgress(session);
        Question question = questionRepository.findById(req.getQuestionId())
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + req.getQuestionId()));
        List<AdaptiveServedQuestion> history = historyOf(session);
        AdaptiveServedQuestion servedRecord = findServedRecord(history, question.getId());
        // 3.7: only the item that was served, and only once. A replayed answer cannot move θ twice.
        if (servedRecord == null) {
            throw new IllegalStateException("That question was not served in this session");
        }
        if (servedRecord.getAnsweredAt() != null) {
            throw new IllegalStateException("That question has already been answered");
        }

        // Stage 0: screen the child's words before grading. Welfare and privacy come before scoring.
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
        Learner learner = Learner.of(session);

        QuestionEvaluationResult eval = autoGradingService.evaluateQuestion(question, req.getSubmittedAnswer());
        BigDecimal maxMarks = eval.getMaxMarks() != null && eval.getMaxMarks().compareTo(BigDecimal.ZERO) > 0
                ? eval.getMaxMarks() : BigDecimal.ONE;
        BigDecimal awarded = eval.getAwardedMarks() != null ? eval.getAwardedMarks() : BigDecimal.ZERO;
        BigDecimal outcomeFraction = awarded.divide(maxMarks, 4, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO).min(BigDecimal.ONE);
        boolean correct = outcomeFraction.doubleValue() >= 0.999;

        String source = servedRecord.getSourceTag();
        boolean scaffoldItem = SOURCE_SCAFFOLD.equals(source);
        boolean restoreItem = SOURCE_CONFIDENCE_RESTORE.equals(source);

        // 3.4: classify the attempt before it touches θ.
        Double expectedSeconds = scaffoldItem ? null : masteryService.expectedSeconds(question);
        AttemptEvidence evidence = scaffoldItem
                ? AttemptEvidence.SCAFFOLD
                : AttemptEvidence.classify(responseSeconds, expectedSeconds, correct, sessionMinutes(session, learner), tuning);

        if (session.getAttempt() != null) {
            quizAttemptAnswerRepository.save(new QuizAttemptAnswer(
                    session.getAttempt(), question, storedAnswer,
                    awarded, maxMarks, eval.getStatus(), eval.getFeedback(), LocalDateTime.now()));
        }
        servedRecord.setSubmittedAnswer(storedAnswer);
        servedRecord.setOutcomeFraction(outcomeFraction);
        servedRecord.setResponseSeconds(responseSeconds);
        servedRecord.setAnsweredAt(LocalDateTime.now());
        servedRecord.setAttemptEvidence(evidence.name());

        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus(eval.getStatus().name());
        res.setAwardedMarks(awarded);
        res.setMaxMarks(maxMarks);
        res.setCorrectAnswer(eval.getCorrectAnswer());
        res.setFeedback(eval.getFeedback());
        res.setAttemptEvidence(evidence.name());

        Integer dominantSubtopicId = getDominantSubtopicId(question);
        String dominantSubtopicName = getDominantSubtopicName(question);

        // Stage 2: diagnose a wrong answer before recording it, so the misconception tag lands on the
        // skill and AI-raised distress stops the session before anything counts against mastery.
        LlmOrchestrationService.DiagnosticResult diag = null;
        if (!correct && !scaffoldItem) {
            diag = diagnoseMistake(question.getQuestionText(), req.getSubmittedAnswer(),
                    eval.getCorrectAnswer(), dominantSubtopicName, learner.ageBand(), knownNames);
            if (diag.pauseSession()) {
                recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS);
                session.setStatus(STATUS_PAUSED);
                sessionRepository.save(session);
                servedRepository.save(servedRecord);
                res.setGuardrailBlocked(true);
                res.setGuardrailReason(diag.reasonCode());
                res.setGentleHint(diag.gentleHint());
                res.setSessionPaused(true);
                res.setSessionCompleted(false);
                fillLadderState(res, session);
                return res;
            }
        }

        // Stage 1: latency-weighted θ update; returns per-skill streaks.
        Map<Integer, SkillUpdate> updates = scaffoldItem ? Map.of()
                : Objects.requireNonNullElse(masteryService.recordOutcome(learner, question, outcomeFraction,
                        responseSeconds, evidence, diag != null ? diag.misconceptionTag() : null), Map.of());

        if (correct) {
            session.setConsecutiveMisses(0);
        } else if (evidence == AttemptEvidence.CAREFUL) {
            session.setConsecutiveMisses(intOf(session.getConsecutiveMisses()) + 1);
        }

        // Stage 3: remediation ladder.
        if (scaffoldItem) {
            boolean completed = req.getInteractionCompleted() != null ? req.getInteractionCompleted() : correct;
            if (completed) stepUp(session, masteryBySubtopic(session));
        } else if (!restoreItem) {
            advanceLadder(session, dominantSubtopicId, dominantSubtopicName, updates, diag, evidence, correct,
                    responseSeconds, expectedSeconds);
        }

        if (diag != null) {
            if (diag.llmCalled() && learner.isChild() && aiTokenUsageRepository != null
                    && learner.child().getParent() != null && learner.child().getParent().getId() != null) {
                AiTokenUsage usage = new AiTokenUsage();
                usage.setUserId(learner.child().getParent().getId());
                usage.setChildProfileId(learner.child().getId());
                usage.setFeature("K3_CHILD_DIAGNOSIS");
                usage.setProvider("GEMINI");
                usage.setPromptTokens(Math.max(0, diag.promptTokens()));
                usage.setCompletionTokens(Math.max(0, diag.completionTokens()));
                usage.setUsedByok(false);
                aiTokenUsageRepository.save(usage);
            }
            servedRecord.setMisconceptionTag(diag.misconceptionTag());
            servedRecord.setDiagnosedReason(diag.whyItHappened());
            servedRecord.setIsolatedConcept(session.getIsolatedConcept() != null
                    ? session.getIsolatedConcept() : diag.isolatedMicroSkill());
            servedRecord.setGentleHint(diag.gentleHint());

            res.setMisconceptionTag(diag.misconceptionTag());
            // diag.whyItHappened() is parent-facing (stored on the served item above), never sent to the child.
            res.setIsolatedConcept(session.getIsolatedConcept() != null
                    ? session.getIsolatedConcept() : diag.isolatedMicroSkill());
            res.setGentleHint(diag.gentleHint());
            res.setGuardrailBlocked(diag.blocked());
            if (diag.blocked()) res.setGuardrailReason(diag.reasonCode());
            if (diag.probe() != null) {
                // 4.3: the one place an extra turn earns its cost. Only the question leaves the server.
                servedRecord.setProbeJson(toJson(probeState(diag.probe())));
                res.setFollowUpProbe(diag.probe().questionText());
            }
        } else if (session.getIsolatedConcept() != null) {
            res.setIsolatedConcept(session.getIsolatedConcept());
        }
        servedRepository.save(servedRecord);

        // 3.4: two tired answers in a row end the session warmly instead of drilling a tired child.
        boolean rest = evidence == AttemptEvidence.FATIGUE && trailingFatigue(history) >= tuning.getFatigueStreakToRest();
        boolean done = rest || intOf(session.getQuestionsServed()) >= intOf(session.getTargetLength());
        if (done) {
            finalizeSessionAndAttempt(session);
        } else {
            sessionRepository.save(session);
        }
        if (rest) {
            res.setRestSuggested(true);
            res.setGentleHint(REST_MESSAGE);
        }
        res.setSessionCompleted(done);
        fillLadderState(res, session);
        return res;
    }

    /**
     * Applies one non-scaffold answer to the ladder.
     *
     * <p>Level 0: a careful miss isolates its skill when the skill has {@code >= 2} careful misses in a
     * row, or one miss that repeats the previous misconception at high confidence (3.2). Levels 1-2: a
     * careful miss on the drill target counts toward stepping down; a mastery-gated streak steps up (3.3).
     */
    private void advanceLadder(AdaptiveQuizSession session, Integer dominantSubtopicId, String dominantName,
                               Map<Integer, SkillUpdate> updates, LlmOrchestrationService.DiagnosticResult diag,
                               AttemptEvidence evidence, boolean correct, Integer responseSeconds, Double expectedSeconds) {
        int level = level(session);
        if (level == LEVEL_FRONTIER) {
            if (correct || evidence != AttemptEvidence.CAREFUL || dominantSubtopicId == null) return;
            if (shouldIsolate(updates.get(dominantSubtopicId), diag)) {
                String label = diag != null && diag.isolatedMicroSkill() != null && !diag.isolatedMicroSkill().isBlank()
                        ? diag.isolatedMicroSkill() : dominantName;
                enterLadder(session, dominantSubtopicId, label);
            }
            return;
        }

        SkillUpdate target = updates.get(session.getIsolatedSubtopicId());
        if (target == null) return; // the item did not exercise the drill target
        if (!correct) {
            if (evidence != AttemptEvidence.CAREFUL) return;
            session.setIsolationMissCount(intOf(session.getIsolationMissCount()) + 1);
            if (session.getIsolationMissCount() >= tuning.getLadderStepDownMisses()) {
                stepDown(session, masteryBySubtopic(session));
            }
        } else if (exitCriterionMet(target, responseSeconds, expectedSeconds)) {
            stepUp(session, masteryBySubtopic(session));
        }
    }

    boolean shouldIsolate(SkillUpdate skill, LlmOrchestrationService.DiagnosticResult diag) {
        if (skill == null) return false;
        if (skill.consecutiveMisses() >= tuning.getIsolationMissThreshold()) return true;
        return skill.consecutiveMisses() >= 1
                && diag != null
                && diag.confidence() >= tuning.getRepeatMisconceptionConfidence()
                && diag.misconceptionTag() != null
                && diag.misconceptionTag().equals(skill.previousMisconceptionTag());
    }

    /** 3.3: two considered correct answers in a row and θ above the exit band, which sits above the entry band. */
    boolean exitCriterionMet(SkillUpdate skill, Integer responseSeconds, Double expectedSeconds) {
        if (skill == null) return false;
        boolean considered = responseSeconds == null || expectedSeconds == null
                || responseSeconds >= tuning.getExitMinSpeedRatio() * expectedSeconds;
        return considered
                && skill.consecutiveCorrect() >= tuning.getExitCorrectStreak()
                && skill.theta() > tuning.getExitThetaThreshold();
    }

    // =============================================================================================
    // Remediation ladder transitions
    // =============================================================================================

    private void enterLadder(AdaptiveQuizSession session, Integer subtopicId, String label) {
        setLevel(session, LEVEL_ISOLATE);
        session.setLadderRootSubtopicId(subtopicId);
        session.setIsolatedSubtopicId(subtopicId);
        session.setIsolatedConcept(label);
        session.setIsolationMissCount(0);
    }

    /** 1 → 2 (prerequisite, or straight to 3 when the skill has none) → 3 → out of the ladder. */
    private void stepDown(AdaptiveQuizSession session, Map<Integer, StudentSubtopicMastery> mastery) {
        int level = level(session);
        session.setIsolationMissCount(0);
        if (level == LEVEL_ISOLATE) {
            Subtopic prereq = prerequisiteOf(session.getIsolatedSubtopicId(), mastery);
            if (prereq != null) {
                setLevel(session, LEVEL_PREREQUISITE);
                session.setIsolatedSubtopicId(prereq.getId());
                session.setIsolatedConcept(prereq.getName());
            } else {
                setLevel(session, LEVEL_SCAFFOLD);
            }
        } else if (level == LEVEL_PREREQUISITE) {
            setLevel(session, LEVEL_SCAFFOLD);
        } else {
            exitLadder(session);
        }
    }

    /** Mastery or a completed scaffold climbs back: 3 → the level it came from, 2 → 1 on the root, 1 → out. */
    private void stepUp(AdaptiveQuizSession session, Map<Integer, StudentSubtopicMastery> mastery) {
        int level = level(session);
        session.setIsolationMissCount(0);
        Integer root = session.getLadderRootSubtopicId();
        boolean onPrerequisite = root != null && !Objects.equals(root, session.getIsolatedSubtopicId());
        if (level == LEVEL_SCAFFOLD && onPrerequisite) {
            setLevel(session, LEVEL_PREREQUISITE);
        } else if (level == LEVEL_PREREQUISITE || (level == LEVEL_SCAFFOLD && root != null)) {
            setLevel(session, LEVEL_ISOLATE);
            session.setIsolatedSubtopicId(root);
            StudentSubtopicMastery m = mastery.get(root);
            if (m != null && m.getSubtopic() != null && onPrerequisite) {
                session.setIsolatedConcept(m.getSubtopic().getName());
            }
        } else {
            exitLadder(session);
        }
    }

    private void exitLadder(AdaptiveQuizSession session) {
        setLevel(session, LEVEL_FRONTIER);
        session.setIsolatedSubtopicId(null);
        session.setLadderRootSubtopicId(null);
        session.setIsolatedConcept(null);
        session.setIsolationMissCount(0);
    }

    /** Older rows can carry remediation_mode with no level, or a level with no target; make them agree. */
    private void normalizeLadder(AdaptiveQuizSession session) {
        if (session.getIsolatedSubtopicId() == null) {
            if (level(session) != LEVEL_FRONTIER || Boolean.TRUE.equals(session.getRemediationMode())) exitLadder(session);
            return;
        }
        if (level(session) == LEVEL_FRONTIER && Boolean.TRUE.equals(session.getRemediationMode())) {
            setLevel(session, LEVEL_ISOLATE);
        }
        if (level(session) >= LEVEL_ISOLATE && session.getLadderRootSubtopicId() == null) {
            session.setLadderRootSubtopicId(session.getIsolatedSubtopicId());
        }
    }

    /**
     * 3.6: {@code prereq(s) = parent(s) ?? argmax_n cooccurrence(s, n) where θ_n > θ_s}. The first reader of
     * {@code Subtopic.parent} and the first caller of {@code findNeighbors}.
     */
    Subtopic prerequisiteOf(Integer subtopicId, Map<Integer, StudentSubtopicMastery> mastery) {
        if (subtopicId == null) return null;
        StudentSubtopicMastery own = mastery.get(subtopicId);
        Subtopic skill = own != null ? own.getSubtopic() : null;
        if (skill != null && skill.getParent() != null) return skill.getParent();
        if (cooccurrenceRepository == null) return null;
        double thetaS = thetaOf(own);
        for (SubtopicCooccurrence pair : cooccurrenceRepository.findNeighbors(subtopicId)) {
            Integer neighbour = Objects.equals(pair.getSubtopicAId(), subtopicId) ? pair.getSubtopicBId() : pair.getSubtopicAId();
            StudentSubtopicMastery n = mastery.get(neighbour);
            if (n != null && n.getSubtopic() != null && thetaOf(n) > thetaS) return n.getSubtopic();
        }
        return null;
    }

    /** After every {@code confidenceRestoreAfterMisses} misses inside the ladder, one easy win. */
    private boolean confidenceRestoreDue(List<AdaptiveServedQuestion> history) {
        int misses = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            AdaptiveServedQuestion sq = history.get(i);
            if (SOURCE_CONFIDENCE_RESTORE.equals(sq.getSourceTag())) return false;
            if (Boolean.TRUE.equals(sq.getRemediationMode()) && sq.getAnsweredAt() != null
                    && sq.getOutcomeFraction() != null && sq.getOutcomeFraction().doubleValue() < 0.999) {
                misses++;
                if (misses >= tuning.getConfidenceRestoreAfterMisses()) return true;
            }
        }
        return false;
    }

    private Integer strongestSkill(Map<Integer, StudentSubtopicMastery> mastery, AdaptiveQuizSession session) {
        return mastery.entrySet().stream()
                .filter(e -> !Objects.equals(e.getKey(), session.getIsolatedSubtopicId())
                        && !Objects.equals(e.getKey(), session.getLadderRootSubtopicId()))
                .filter(e -> e.getValue().getAttempts() != null && e.getValue().getAttempts() > 0)
                .max(Comparator.comparingDouble(e -> thetaOf(e.getValue())))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static int trailingFatigue(List<AdaptiveServedQuestion> history) {
        int streak = 0;
        for (int i = history.size() - 1; i >= 0; i--) {
            AdaptiveServedQuestion sq = history.get(i);
            if (sq.getAnsweredAt() == null) continue;
            if (!AttemptEvidence.FATIGUE.name().equals(sq.getAttemptEvidence())) break;
            streak++;
        }
        return streak;
    }

    // =============================================================================================
    // Disambiguating probe (Step 4.3)
    // =============================================================================================

    /**
     * Settles an ambiguous diagnosis with the child's answer to its probe. Diagnostic only: it never counts
     * toward the session length and never moves theta. A matched candidate replaces AMBIGUOUS_REGROUPING on
     * the original item and on the skill, so a repeat of the same misconception can isolate it after one miss.
     */
    private AdaptiveProbeResponse probe(AdaptiveQuizSession session, AdaptiveProbeAnswerRequest req, List<String> knownNames) {
        requireInProgress(session);
        AdaptiveServedQuestion served = findServedRecord(historyOf(session), req.getQuestionId());
        if (served == null || served.getProbeJson() == null) {
            throw new IllegalStateException("That question has no follow-up probe");
        }
        Map<String, Object> state = readProbeState(served.getProbeJson());
        if (Boolean.TRUE.equals(state.get("answered"))) {
            throw new IllegalStateException("That follow-up has already been answered");
        }
        String probeQuestion = String.valueOf(state.get("questionText"));
        String probeKey = String.valueOf(state.get("correctAnswer"));

        AdaptiveProbeResponse res = new AdaptiveProbeResponse();
        res.setQuestionId(req.getQuestionId());
        res.setMisconceptionTag(served.getMisconceptionTag());
        state.put("answered", true);

        AiGuardrailService.GuardrailCheckResult screen = guardrail().guardAndScrubInput(
                req.getSubmittedAnswer(), knownNames, true, true, probeQuestion, probeKey);
        if (screen.blocked()) {
            String category = ChildSafetyService.categoryForGuardrailReason(screen.reasonCode());
            if (category != null) recordSafetyEvent(session, category);
            if (screen.pauseSession()) {
                session.setStatus(STATUS_PAUSED);
                sessionRepository.save(session);
            }
            served.setProbeJson(toJson(state));
            servedRepository.save(served);
            res.setGuardrailBlocked(true);
            res.setGuardrailReason(screen.reasonCode());
            res.setGentleHint(screen.safeMessage());
            res.setSessionPaused(screen.pauseSession());
            return res;
        }

        String answer = firstInteger(req.getSubmittedAnswer());
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> candidates = (Map<String, Map<String, Object>>) state.getOrDefault("candidates", Map.of());
        String matched = null;
        for (Map.Entry<String, Map<String, Object>> c : candidates.entrySet()) {
            if (answer != null && answer.equals(String.valueOf(c.getValue().get("answer")))) {
                matched = c.getKey();
                break;
            }
        }
        if (matched != null) {
            Map<String, Object> cand = candidates.get(matched);
            served.setMisconceptionTag(matched);
            served.setDiagnosedReason(String.valueOf(cand.get("parentReason")));
            served.setGentleHint(String.valueOf(cand.get("childHint")));
            state.put("resolvedTag", matched);
            masteryService.recordMisconception(Learner.of(session), getDominantSubtopicId(served.getQuestion()), matched);
            res.setResolved(true);
            res.setMisconceptionTag(matched);
            res.setGentleHint(String.valueOf(cand.get("childHint")));
        } else {
            boolean right = answer != null && answer.equals(firstInteger(probeKey));
            res.setProbeCorrect(right);
            res.setGentleHint(right ? "That's it! You worked that one out." : "Good try! Let's keep practising together.");
        }
        served.setProbeJson(toJson(state));
        servedRepository.save(served);
        return res;
    }

    private static Map<String, Object> probeState(K3MisconceptionClassifier.Probe probe) {
        Map<String, Object> candidates = new LinkedHashMap<>();
        probe.candidates().forEach((tag, c) -> {
            Map<String, Object> cand = new LinkedHashMap<>();
            cand.put("answer", c.answer());
            cand.put("confidence", c.confidence());
            cand.put("parentReason", c.parentReason());
            cand.put("childHint", c.childHint());
            candidates.put(tag, cand);
        });
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("questionText", probe.questionText());
        state.put("correctAnswer", probe.correctAnswer());
        state.put("candidates", candidates);
        state.put("answered", false);
        state.put("resolvedTag", null);
        return state;
    }

    private Map<String, Object> readProbeState(String json) {
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("That question has no follow-up probe");
        }
    }

    private static String firstInteger(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(text);
        return m.find() ? String.valueOf(Long.parseLong(m.group())) : null;
    }

    // =============================================================================================
    // Reports, blocked input, helpers
    // =============================================================================================

    private AdaptiveSessionReportResponse report(AdaptiveQuizSession session) {
        finalizeSessionAndAttempt(session);
        Learner learner = Learner.of(session);
        Integer courseId = session.getCourse().getId();
        MasteryService.ParentMasterySummary parentSummary = learner.isChild()
                ? masteryService.summarizeParentMastery(learner, courseId)
                : masteryService.summarizeParentMastery(session.getStudent().getId(), courseId);
        List<String> misconceptions = historyOf(session).stream()
                .map(AdaptiveServedQuestion::getMisconceptionTag)
                .filter(tag -> tag != null && !tag.isBlank())
                .distinct()
                .toList();

        AdaptiveSessionReportResponse report = new AdaptiveSessionReportResponse();
        report.setSessionId(session.getId());
        report.setCourseId(courseId);
        report.setStatus(session.getStatus());
        report.setQuestionsServed(session.getQuestionsServed());
        report.setMasteryMap(toMasteryDtos(masteryFor(session)));
        report.setStrengthsSummary(parentSummary != null ? parentSummary.strengths() : List.of());
        report.setFocusGapsSummary(parentSummary != null ? parentSummary.focusGaps() : List.of());
        report.setDiagnosedMisconceptions(misconceptions);
        return report;
    }

    private void finalizeSessionAndAttempt(AdaptiveQuizSession session) {
        if (!STATUS_PAUSED.equals(session.getStatus())) {
            session.setStatus(STATUS_COMPLETED);
        }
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
        servedRecord.setAnsweredAt(LocalDateTime.now());
        servedRepository.save(servedRecord);
        boolean done = false;
        if (screen.pauseSession()) {
            session.setStatus(STATUS_PAUSED);
            sessionRepository.save(session);
        } else {
            done = intOf(session.getQuestionsServed()) >= intOf(session.getTargetLength());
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
        fillLadderState(res, session);
        return res;
    }

    private void recordSafetyEvent(AdaptiveQuizSession session, String category) {
        if (childSafetyService != null && session.getChildProfile() != null) {
            childSafetyService.record(session.getChildProfile(), session, category);
        }
    }

    private AdaptiveQuizSession loadStudentSession(User student, Integer sessionId) {
        return sessionRepository.findByIdAndStudentId(sessionId, student.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Adaptive session not found: " + sessionId));
    }

    private AdaptiveQuizSession loadChildSession(ChildPrincipal principal, Integer sessionId) {
        if (principal == null) throw new AccessDeniedException("A child learning session is required");
        return sessionRepository.findByIdAndChildProfileId(sessionId, principal.childProfileId())
                .orElseThrow(() -> new ResourceNotFoundException("Adaptive session not found: " + sessionId));
    }

    private ChildProfile loadChild(ChildPrincipal principal) {
        if (principal == null || childProfileRepository == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        return childProfileRepository.findByIdAndParentId(principal.childProfileId(), principal.parentId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Learner not found"));
    }

    private static void requireInProgress(AdaptiveQuizSession session) {
        if (!STATUS_IN_PROGRESS.equals(session.getStatus())) {
            throw new IllegalStateException("Session is not IN_PROGRESS");
        }
    }

    private List<AdaptiveServedQuestion> historyOf(AdaptiveQuizSession session) {
        List<AdaptiveServedQuestion> history = servedRepository.findBySessionIdOrderByOrderIndex(session.getId());
        return history != null ? history : List.of();
    }

    private List<StudentSubtopicMastery> masteryFor(AdaptiveQuizSession session) {
        Learner learner = Learner.of(session);
        Integer courseId = session.getCourse().getId();
        List<StudentSubtopicMastery> list = learner.isChild()
                ? masteryService.getMasteryForCourse(learner, courseId)
                : masteryService.getStudentMasteryForCourse(session.getStudent().getId(), courseId);
        return list != null ? list : List.of();
    }

    private Map<Integer, StudentSubtopicMastery> masteryBySubtopic(AdaptiveQuizSession session) {
        Map<Integer, StudentSubtopicMastery> map = new HashMap<>();
        for (StudentSubtopicMastery m : masteryFor(session)) {
            if (m.getSubtopic() != null) map.put(m.getSubtopic().getId(), m);
        }
        return map;
    }

    private List<SubtopicMasteryDto> toMasteryDtos(List<StudentSubtopicMastery> list) {
        LocalDateTime now = LocalDateTime.now();
        return list.stream().map(m -> {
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

    private Long sessionMinutes(AdaptiveQuizSession session, Learner learner) {
        if (!learner.isChild() || session.getCreatedAt() == null) return null;
        return Duration.between(session.getCreatedAt(), LocalDateTime.now()).toMinutes();
    }

    private Integer getDominantSubtopicId(Question q) {
        Subtopic s = dominantSubtopic(q);
        return s != null ? s.getId() : null;
    }

    private String getDominantSubtopicName(Question q) {
        Subtopic s = dominantSubtopic(q);
        return s != null ? s.getName() : "";
    }

    private static Subtopic dominantSubtopic(Question q) {
        if (q == null || q.getSubtopics() == null || q.getSubtopics().isEmpty()) return null;
        return q.getSubtopics().stream()
                .filter(qs -> qs.getSubtopic() != null)
                .max(Comparator.comparing(qs -> qs.getWeight() != null ? qs.getWeight() : BigDecimal.ZERO))
                .map(QuestionSubtopic::getSubtopic).orElse(null);
    }

    private boolean hasSubtopic(Question q, Integer subtopicId) {
        if (q == null || subtopicId == null || q.getSubtopics() == null) return false;
        return q.getSubtopics().stream()
                .anyMatch(qs -> qs.getSubtopic() != null && Objects.equals(qs.getSubtopic().getId(), subtopicId));
    }

    private static AdaptiveServedQuestion findServedRecord(List<AdaptiveServedQuestion> history, Integer questionId) {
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

    /** Names to keep out of AI prompts: the child's nickname, or a legacy student's name. */
    private static List<String> knownNamesFor(AdaptiveQuizSession session, User student) {
        if (session.getChildProfile() != null && session.getChildProfile().getNickname() != null) {
            return List.of(session.getChildProfile().getNickname());
        }
        return (student != null && student.getName() != null && !student.getName().isBlank())
                ? List.of(student.getName()) : List.of();
    }

    static Integer sanitizeResponseSeconds(Integer seconds) {
        return (seconds != null && seconds >= 0 && seconds <= MAX_RESPONSE_SECONDS) ? seconds : null;
    }

    private static int normalizeLength(Integer targetLength) {
        return targetLength != null && targetLength >= 1 ? targetLength : 10;
    }

    private static int level(AdaptiveQuizSession session) {
        return session.getRemediationLevel() != null ? session.getRemediationLevel() : LEVEL_FRONTIER;
    }

    /** remediation_mode always mirrors the ladder level, so the row and the client can never disagree. */
    private static void setLevel(AdaptiveQuizSession session, int level) {
        session.setRemediationLevel(level);
        session.setRemediationMode(level > LEVEL_FRONTIER);
    }

    private static void fillLadderState(AdaptiveAnswerResponse res, AdaptiveQuizSession session) {
        res.setRemediationMode(level(session) > LEVEL_FRONTIER);
        res.setRemediationLevel(level(session));
        res.setConsecutiveMisses(session.getConsecutiveMisses());
    }

    private static double thetaOf(StudentSubtopicMastery m) {
        return m != null && m.getTheta() != null ? m.getTheta().doubleValue() : 0.0;
    }

    private static int intOf(Integer value) {
        return value != null ? value : 0;
    }

    private AdaptiveNextQuestionResponse toNextResponse(AdaptiveQuizSession session, AdaptiveServedQuestion served) {
        Question q = served.getQuestion();
        boolean ladderItem = Boolean.TRUE.equals(served.getRemediationMode());
        AdaptiveNextQuestionResponse res = new AdaptiveNextQuestionResponse();
        res.setSessionId(session.getId());
        res.setQuestionId(q.getId());
        res.setOrderIndex(served.getOrderIndex());
        res.setQuestionText(q.getQuestionText());
        res.setQuestionType(q.getQuestionType() != null ? q.getQuestionType().name() : null);
        res.setOptionsJson(q.getOptionsJson());
        res.setPredictedCorrectProbability(served.getPredictedPCorrect());
        res.setSourceTag(served.getSourceTag());
        res.setRemediationMode(ladderItem);
        res.setIsolatedConcept(ladderItem ? served.getIsolatedConcept() : null);
        res.setRemediationLevel(level(session));
        res.setScaffold(SOURCE_SCAFFOLD.equals(served.getSourceTag()));
        res.setCountsTowardLength(!SOURCE_CONFIDENCE_RESTORE.equals(served.getSourceTag()));
        res.setSubtopicNames(q.getSubtopics() != null
                ? q.getSubtopics().stream().filter(qs -> qs.getSubtopic() != null).map(qs -> qs.getSubtopic().getName()).toList()
                : List.of());
        return res;
    }

    private AdaptiveSessionResponse toSessionResponse(AdaptiveQuizSession s) {
        AdaptiveSessionResponse res = new AdaptiveSessionResponse();
        res.setSessionId(s.getId());
        res.setAttemptId(s.getAttempt() != null ? s.getAttempt().getId() : null);
        res.setCourseId(s.getCourse().getId());
        res.setTargetLength(s.getTargetLength());
        res.setQuestionsServed(s.getQuestionsServed());
        res.setStatus(s.getStatus());
        return res;
    }

    private String toJson(Map<String, Object> map) {
        try { return objectMapper.writeValueAsString(map); } catch (Exception e) { return "{}"; }
    }

    private static double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private record ScoredCandidate(Question question, double pCorrect, double finalScore, String sourceTag,
                                   Map<String, Object> breakdown) {}

    private record Selection(ScoredCandidate candidate, String sourceTag, boolean countsTowardLength, boolean ladderItem) {}
}
