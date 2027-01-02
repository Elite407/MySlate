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
import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Supplier;

/**
 * Adaptive practice engine (Phase 3.5 Step 3).
 *
 * <p>Item selection targets a band-conditioned success probability with an asymmetric information gain
 * (3.1). Isolation is triggered per skill on evidence (3.2) and left only on a mastery-gated streak with
 * hysteresis (3.3). Every answer is classified by latency before it moves θ (3.4). A skill that keeps
 * failing walks down the remediation ladder (3.6): isolate, step down to a prerequisite, then a concrete
 * manipulative scaffold. Sessions are optimistically locked and serve one unanswered item at a time (3.7).
 *
 * <p>This class runs the session. {@link QuestionSelector} picks questions, {@link RemediationLadder} handles a
 * skill that keeps failing, and {@link PracticeResponses} builds the replies.</p>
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

    public static final String NUMBER_PLEASE = "Try typing a number, like 7. A guess is fine!";

    /** Longest believable answer time; anything else is treated as unknown. */
    static final int MAX_RESPONSE_SECONDS = 3600;

    private final AdaptiveQuizSessionRepository sessionRepository;
    private final AdaptiveServedQuestionRepository servedRepository;
    private final QuestionRepository questionRepository;
    private final CourseRepository courseRepository;
    private final AutoGradingService autoGradingService;
    private final MasteryService masteryService;
    private final RemediationLadder ladder;
    private final QuestionSelector selector;
    private final PracticeResponses responses;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private LlmOrchestrationService llmOrchestrationService;
    private AiGuardrailService aiGuardrailService;
    private ChildSafetyService childSafetyService;
    private ChildProfileRepository childProfileRepository;
    private AiTokenUsageRepository aiTokenUsageRepository;
    private K3TuningProperties tuning = new K3TuningProperties();
    private TransactionTemplate transactions;
    private EntityManagerFactory entityManagerFactory;

    public AdaptiveQuizService(
            AdaptiveQuizSessionRepository sessionRepository,
            AdaptiveServedQuestionRepository servedRepository,
            QuestionRepository questionRepository,
            QuestionStatsRepository questionStatsRepository,
            CourseRepository courseRepository,
            AutoGradingService autoGradingService,
            MasteryService masteryService) {
        this.sessionRepository = sessionRepository;
        this.servedRepository = servedRepository;
        this.questionRepository = questionRepository;
        this.courseRepository = courseRepository;
        this.autoGradingService = autoGradingService != null ? autoGradingService : new AutoGradingService();
        this.masteryService = masteryService;
        this.ladder = new RemediationLadder(masteryService);
        this.selector = new QuestionSelector(questionStatsRepository, masteryService, ladder);
        this.responses = new PracticeResponses(masteryService, ladder);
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
        ladder.setCooccurrenceRepository(cooccurrenceRepository);
    }

    @Autowired(required = false)
    public void setTuning(K3TuningProperties tuning) {
        if (tuning == null) return;
        this.tuning = tuning;
        ladder.setTuning(tuning);
        selector.setTuning(tuning);
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager manager) {
        this.transactions = new TransactionTemplate(manager);
    }

    @Autowired(required = false)
    public void setEntityManagerFactory(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    private AiGuardrailService guardrail() {
        return aiGuardrailService != null ? aiGuardrailService : new AiGuardrailService();
    }

    // =============================================================================================
    // Child entry points (/api/slate)
    // =============================================================================================

    /** A child starts practice on a K-3 curriculum course. */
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
        return responses.toSessionResponse(sessionRepository.save(session));
    }

    @Transactional
    public AdaptiveNextQuestionResponse getNextQuestionForChild(ChildPrincipal principal, Integer sessionId) {
        return nextQuestion(loadChildSession(principal, sessionId));
    }

    /**
     * Not one transaction on purpose: diagnosing a mistake can wait seconds for the AI service, and no database
     * connection is held meanwhile. A mistake is therefore marked, diagnosed, and only then recorded, after
     * checking again that the session is still running and the question still unanswered. Everything else is
     * finished in the first transaction.
     */
    public AdaptiveAnswerResponse submitAnswerForChild(ChildPrincipal principal, Integer sessionId, AdaptiveAnswerRequest req) {
        Marked marked = inTransaction(() -> mark(loadChildSession(principal, sessionId), req));
        if (marked.response() != null) return marked.response();

        RequestConnection.release(entityManagerFactory);
        Mistake mistake = marked.mistake();
        LlmOrchestrationService.DiagnosticResult diag = diagnoseMistake(mistake.questionText(), req.getSubmittedAnswer(),
                mistake.eval().getCorrectAnswer(), mistake.skillName(), mistake.ageBand(), mistake.knownNames());

        return inTransaction(() -> record(openItem(loadChildSession(principal, sessionId), req.getQuestionId()),
                req, mistake.screen(), mistake.eval(), diag));
    }

    @Transactional
    public AdaptiveProbeResponse answerProbeForChild(ChildPrincipal principal, Integer sessionId, AdaptiveProbeAnswerRequest req) {
        AdaptiveQuizSession session = loadChildSession(principal, sessionId);
        return probe(session, req, knownNamesFor(session));
    }

    @Transactional
    public AdaptiveSessionReportResponse completeChildSession(ChildPrincipal principal, Integer sessionId) {
        AdaptiveQuizSession session = loadChildSession(principal, sessionId);
        finalizeSession(session);
        return responses.report(session, historyOf(session));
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
            return responses.toNextResponse(session, last);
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

        Map<Integer, StudentSubtopicMastery> mastery = ladder.masteryBySubtopic(session);
        QuestionSelector.Selection selection = selector.select(session, history, candidates, mastery, selector.difficulties(candidates),
                Learner.of(session).ageBand(), LocalDateTime.now());

        AdaptiveServedQuestion served = new AdaptiveServedQuestion();
        served.setSession(session);
        served.setQuestion(selection.candidate().question());
        served.setOrderIndex(history.size() + 1);
        served.setPredictedPCorrect(BigDecimal.valueOf(selection.candidate().pCorrect()).setScale(4, RoundingMode.HALF_UP));
        served.setFinalScore(BigDecimal.valueOf(selection.candidate().finalScore()).setScale(4, RoundingMode.HALF_UP));
        served.setScoreBreakdown(toJson(selection.candidate().breakdown()));
        served.setSourceTag(selection.sourceTag());
        served.setRemediationMode(selection.ladderItem());
        if (selection.ladderItem()) {
            served.setIsolatedConcept(session.getIsolatedConcept());
        }
        servedRepository.save(served);

        if (selection.countsTowardLength()) {
            session.setQuestionsServed(intOf(session.getQuestionsServed()) + 1);
        }
        sessionRepository.save(session);
        return responses.toNextResponse(session, served);
    }

    // =============================================================================================
    // Answering
    // =============================================================================================

    /** A served question that is still waiting for its answer. */
    private record OpenItem(AdaptiveQuizSession session, Question question, List<AdaptiveServedQuestion> history,
                            AdaptiveServedQuestion served) {}

    /** What the diagnosis needs, as plain values: no entity outlives the transaction that loaded it. */
    private record Mistake(AiGuardrailService.GuardrailCheckResult screen, QuestionEvaluationResult eval,
                           String questionText, String skillName, String ageBand, List<String> knownNames) {}

    /** Exactly one is set: the finished reply, or a mistake to diagnose, of which nothing is saved yet. */
    private record Marked(AdaptiveAnswerResponse response, Mistake mistake) {}

    private OpenItem openItem(AdaptiveQuizSession session, Integer questionId) {
        // Includes PAUSED: once a session stops for the child's wellbeing, nothing more is graded.
        requireInProgress(session);
        Question question = questionRepository.findById(questionId)
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + questionId));
        List<AdaptiveServedQuestion> history = historyOf(session);
        AdaptiveServedQuestion servedRecord = findServedRecord(history, question.getId());
        // 3.7: only the item that was served, and only once. A replayed answer cannot move θ twice.
        if (servedRecord == null) {
            throw new IllegalStateException("That question was not served in this session");
        }
        if (servedRecord.getAnsweredAt() != null) {
            throw new IllegalStateException("That question has already been answered");
        }
        return new OpenItem(session, question, history, servedRecord);
    }

    private Marked mark(AdaptiveQuizSession session, AdaptiveAnswerRequest req) {
        OpenItem item;
        try {
            item = openItem(session, req.getQuestionId());
        } catch (IllegalStateException refused) {
            AdaptiveAnswerResponse saved = savedReply(session, req);
            if (saved == null) throw refused;
            return new Marked(saved, null);
        }
        Question question = item.question();
        List<String> knownNames = knownNamesFor(session);

        // Stage 0: screen the child's words before grading. Welfare and privacy come before scoring.
        AiGuardrailService.GuardrailCheckResult screen = guardrail().guardAndScrubInput(
                req.getSubmittedAnswer(), knownNames, true, true, question.getQuestionText(), question.getCorrectAnswer());
        if (screen.blocked()) {
            return new Marked(respondToBlockedInput(session, question, item.served(), screen), null);
        }

        // Graded on what the child wrote; persisted only in scrubbed form.
        QuestionEvaluationResult eval = autoGradingService.evaluateQuestion(question, req.getSubmittedAnswer());
        if (isCorrect(outcomeOf(eval)) || SOURCE_SCAFFOLD.equals(item.served().getSourceTag())) {
            return new Marked(record(item, req, screen, eval, null), null);
        }
        if (question.getQuestionType() == QuestionType.NUMERICAL && eval.getStatus() == EvaluationStatus.INVALID_SUBMISSION) {
            return new Marked(askForANumber(session, question, screen), null);
        }
        return new Marked(null, new Mistake(screen, eval, question.getQuestionText(),
                QuestionSkills.getDominantSubtopicName(question), Learner.of(session).ageBand(), knownNames));
    }

    /**
     * The reply to an answer that is already saved, for a child whose first reply got lost on the way. Built from
     * what was saved, so nothing is counted or diagnosed again. Null when this is not the same answer sent again;
     * a paused session is never replayed, because its calm screen must come first.
     */
    private AdaptiveAnswerResponse savedReply(AdaptiveQuizSession session, AdaptiveAnswerRequest req) {
        if (STATUS_PAUSED.equals(session.getStatus())) return null;
        List<AdaptiveServedQuestion> history = historyOf(session);
        AdaptiveServedQuestion served = findServedRecord(history, req.getQuestionId());
        if (served == null || served.getAnsweredAt() == null || served.getOutcomeFraction() == null) return null;
        Question question = served.getQuestion();
        AiGuardrailService.GuardrailCheckResult screen = guardrail().guardAndScrubInput(req.getSubmittedAnswer(),
                knownNamesFor(session), true, true, question.getQuestionText(), question.getCorrectAnswer());
        if (screen.blocked() || !Objects.equals(screen.sanitizedText(), served.getSubmittedAnswer())) return null;

        QuestionEvaluationResult eval = autoGradingService.evaluateQuestion(question, req.getSubmittedAnswer());
        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus(eval.getStatus().name());
        res.setAwardedMarks(awardedOf(eval));
        res.setMaxMarks(maxMarksOf(eval));
        res.setAttemptEvidence(served.getAttemptEvidence());
        res.setMisconceptionTag(served.getMisconceptionTag());
        res.setIsolatedConcept(served.getMisconceptionTag() != null ? served.getIsolatedConcept() : session.getIsolatedConcept());
        res.setGentleHint(served.getGentleHint());
        if (served.getProbeJson() != null) {
            Map<String, Object> probe = readProbeState(served.getProbeJson());
            if (!Boolean.TRUE.equals(probe.get("answered"))) res.setFollowUpProbe((String) probe.get("questionText"));
        }
        boolean done = STATUS_COMPLETED.equals(session.getStatus());
        if (done && trailingFatigue(history) >= tuning.getFatigueStreakToRest()) {
            res.setRestSuggested(true);
            res.setGentleHint(REST_MESSAGE);
        }
        res.setSessionCompleted(done);
        PracticeResponses.fillLadderState(res, session);
        return res;
    }

    /** "idk" to a sum is not a wrong answer: nothing is graded or saved, and the question stays open. */
    private AdaptiveAnswerResponse askForANumber(AdaptiveQuizSession session, Question question,
                                                 AiGuardrailService.GuardrailCheckResult screen) {
        if (screen.personalInfoDisclosed()) {
            recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_PERSONAL_INFO);
        }
        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus(EvaluationStatus.INVALID_SUBMISSION.name());
        res.setGentleHint(NUMBER_PLEASE);
        PracticeResponses.fillLadderState(res, session);
        return res;
    }

    private static BigDecimal maxMarksOf(QuestionEvaluationResult eval) {
        return eval.getMaxMarks() != null && eval.getMaxMarks().compareTo(BigDecimal.ZERO) > 0
                ? eval.getMaxMarks() : BigDecimal.ONE;
    }

    private static BigDecimal awardedOf(QuestionEvaluationResult eval) {
        return eval.getAwardedMarks() != null ? eval.getAwardedMarks() : BigDecimal.ZERO;
    }

    private static BigDecimal outcomeOf(QuestionEvaluationResult eval) {
        return awardedOf(eval).divide(maxMarksOf(eval), 4, RoundingMode.HALF_UP).max(BigDecimal.ZERO).min(BigDecimal.ONE);
    }

    private static boolean isCorrect(BigDecimal outcomeFraction) {
        return outcomeFraction.doubleValue() >= 0.999;
    }

    /** Saves one marked answer. {@code diag} is null when the answer needed no diagnosis. */
    private AdaptiveAnswerResponse record(OpenItem item, AdaptiveAnswerRequest req, AiGuardrailService.GuardrailCheckResult screen,
                                          QuestionEvaluationResult eval, LlmOrchestrationService.DiagnosticResult diag) {
        AdaptiveQuizSession session = item.session();
        Question question = item.question();
        List<AdaptiveServedQuestion> history = item.history();
        AdaptiveServedQuestion servedRecord = item.served();
        if (screen.personalInfoDisclosed()) {
            recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_PERSONAL_INFO);
        }
        Integer responseSeconds = sanitizeResponseSeconds(req.getResponseSeconds());
        Learner learner = Learner.of(session);
        BigDecimal outcomeFraction = outcomeOf(eval);
        boolean correct = isCorrect(outcomeFraction);

        String source = servedRecord.getSourceTag();
        boolean scaffoldItem = SOURCE_SCAFFOLD.equals(source);
        boolean restoreItem = SOURCE_CONFIDENCE_RESTORE.equals(source);

        // 3.4: classify the attempt before it touches θ.
        Double expectedSeconds = scaffoldItem ? null : masteryService.expectedSeconds(question);
        AttemptEvidence evidence = scaffoldItem
                ? AttemptEvidence.SCAFFOLD
                : AttemptEvidence.classify(responseSeconds, expectedSeconds, correct, sessionMinutes(session), tuning);

        servedRecord.setSubmittedAnswer(screen.sanitizedText());
        servedRecord.setOutcomeFraction(outcomeFraction);
        servedRecord.setResponseSeconds(responseSeconds);
        markAnswered(session, servedRecord);
        servedRecord.setAttemptEvidence(evidence.name());

        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus(eval.getStatus().name());
        res.setAwardedMarks(awardedOf(eval));
        res.setMaxMarks(maxMarksOf(eval));
        res.setAttemptEvidence(evidence.name());

        Integer dominantSubtopicId = QuestionSkills.getDominantSubtopicId(question);
        String dominantSubtopicName = QuestionSkills.getDominantSubtopicName(question);

        // Stage 2: a wrong answer was diagnosed before it is recorded, so the misconception tag lands on the
        // skill and AI-raised distress stops the session before anything counts against mastery.
        if (diag != null && diag.pauseSession()) {
            recordSafetyEvent(session, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS);
            session.setStatus(STATUS_PAUSED);
            sessionRepository.save(session);
            servedRepository.save(servedRecord);
            res.setGuardrailBlocked(true);
            res.setGuardrailReason(diag.reasonCode());
            res.setGentleHint(diag.gentleHint());
            res.setSessionPaused(true);
            res.setSessionCompleted(false);
            PracticeResponses.fillLadderState(res, session);
            return res;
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
            if (completed) ladder.stepUp(session, ladder.masteryBySubtopic(session));
        } else if (!restoreItem) {
            ladder.advance(session, dominantSubtopicId, dominantSubtopicName, updates, diag, evidence, correct,
                    responseSeconds, expectedSeconds);
        }

        if (diag != null) {
            if (diag.llmCalled() && aiTokenUsageRepository != null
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
            finalizeSession(session);
        } else {
            sessionRepository.save(session);
        }
        if (rest) {
            res.setRestSuggested(true);
            res.setGentleHint(REST_MESSAGE);
        }
        res.setSessionCompleted(done);
        PracticeResponses.fillLadderState(res, session);
        return res;
    }

    /**
     * Always changes the session too, so two answers to one item that commit together conflict on its version
     * and only one counts, even when the answer changes nothing else about the session.
     */
    private static void markAnswered(AdaptiveQuizSession session, AdaptiveServedQuestion served) {
        LocalDateTime now = LocalDateTime.now();
        served.setAnsweredAt(now);
        session.setUpdatedAt(now);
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
            masteryService.recordMisconception(Learner.of(session), QuestionSkills.getDominantSubtopicId(served.getQuestion()), matched);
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
    // Blocked input, helpers
    // =============================================================================================

    private void finalizeSession(AdaptiveQuizSession session) {
        if (!STATUS_PAUSED.equals(session.getStatus())) {
            session.setStatus(STATUS_COMPLETED);
        }
        sessionRepository.save(session);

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
        markAnswered(session, servedRecord);
        servedRepository.save(servedRecord);
        boolean done = false;
        if (screen.pauseSession()) {
            session.setStatus(STATUS_PAUSED);
            sessionRepository.save(session);
        } else {
            done = intOf(session.getQuestionsServed()) >= intOf(session.getTargetLength());
            if (done) finalizeSession(session); else sessionRepository.save(session);
        }

        AdaptiveAnswerResponse res = new AdaptiveAnswerResponse();
        res.setQuestionId(question.getId());
        res.setEvaluationStatus("NOT_EVALUATED");
        res.setGuardrailBlocked(true);
        res.setGuardrailReason(screen.reasonCode());
        res.setGentleHint(screen.safeMessage());
        res.setSessionPaused(screen.pauseSession());
        res.setSessionCompleted(done);
        PracticeResponses.fillLadderState(res, session);
        return res;
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transactions == null ? work.get() : transactions.execute(status -> work.get());
    }

    private void recordSafetyEvent(AdaptiveQuizSession session, String category) {
        if (childSafetyService != null && session.getChildProfile() != null) {
            childSafetyService.record(session.getChildProfile(), session, category);
        }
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

    private Long sessionMinutes(AdaptiveQuizSession session) {
        if (session.getCreatedAt() == null) return null;
        return Duration.between(session.getCreatedAt(), LocalDateTime.now()).toMinutes();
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
        LlmOrchestrationService localDiag = new LlmOrchestrationService(objectMapper);
        localDiag.setAiGuardrailService(guardrail());
        return localDiag.diagnoseAdaptiveMistake(
                questionText, submittedAnswer, correctAnswer, skillName, ageBand, knownNames);
    }

    /** The child's nickname, kept out of AI prompts. */
    private static List<String> knownNamesFor(AdaptiveQuizSession session) {
        ChildProfile child = session.getChildProfile();
        return child != null && child.getNickname() != null ? List.of(child.getNickname()) : List.of();
    }

    static Integer sanitizeResponseSeconds(Integer seconds) {
        return (seconds != null && seconds >= 0 && seconds <= MAX_RESPONSE_SECONDS) ? seconds : null;
    }

    private static int normalizeLength(Integer targetLength) {
        return targetLength != null && targetLength >= 1 ? targetLength : 10;
    }

    private static int intOf(Integer value) {
        return value != null ? value : 0;
    }

    private String toJson(Map<String, Object> map) {
        try { return objectMapper.writeValueAsString(map); } catch (Exception e) { return "{}"; }
    }
}
