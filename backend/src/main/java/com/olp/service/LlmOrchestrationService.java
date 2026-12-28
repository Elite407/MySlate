package com.olp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.dto.*;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Service
public class LlmOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(LlmOrchestrationService.class);
    // Total budget is connect + read = 5000 ms. The Python side caps its Gemini work at 3500 ms
    // (gemini_rotator.DEFAULT_BUDGET_MS) so a Tier-1 answer arrives before this read timeout fires;
    // otherwise the Gemini cost is paid and the answer discarded.
    static final int DEFAULT_CONNECT_TIMEOUT_MS = 1000;
    static final int DEFAULT_READ_TIMEOUT_MS = 4000;
    static final String FALLBACK_METRIC = "ai.service.fallback";
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Autowired(required = false)
    private AiGuardrailService aiGuardrailService;

    private MeterRegistry meterRegistry;

    @Value("${app.ai.service-url:http://localhost:8000}")
    private String aiServiceUrl;

    public LlmOrchestrationService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(DEFAULT_CONNECT_TIMEOUT_MS);
        factory.setReadTimeout(DEFAULT_READ_TIMEOUT_MS);
        this.restTemplate = new RestTemplate(factory);
    }

    @Autowired(required = false)
    public void setAiGuardrailService(AiGuardrailService aiGuardrailService) {
        this.aiGuardrailService = aiGuardrailService;
    }

    @Autowired(required = false)
    public void setMeterRegistry(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * Records that a call to the Python ai-service was not used and a local fallback served the
     * request instead. These used to log at DEBUG, which hid a completely undeployed ai-service:
     * every child diagnosis silently fell through to the weaker Java classifier.
     */
    void recordFallback(String endpoint, String reason, Object detail) {
        log.warn("ai-service {} fell back to local handling (reason={}): {}", endpoint, reason, detail);
        if (meterRegistry != null) {
            Counter.builder(FALLBACK_METRIC)
                    .description("Requests served locally because the Python ai-service was unavailable or errored")
                    .tag("endpoint", endpoint)
                    .tag("reason", reason)
                    .register(meterRegistry)
                    .increment();
        }
    }

    static String fallbackReason(Exception e) {
        if (e instanceof HttpStatusCodeException http) {
            return "HTTP_" + http.getStatusCode().value();
        }
        if (e instanceof org.springframework.web.client.ResourceAccessException) {
            return "UNREACHABLE";
        }
        return "ERROR";
    }

    private AiGuardrailService guardrail() {
        return aiGuardrailService != null ? aiGuardrailService : new AiGuardrailService();
    }

    String buildEndpointUrl(String path) {
        String raw = (aiServiceUrl != null && !aiServiceUrl.isBlank()) ? aiServiceUrl.trim() : "http://localhost:8000";
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        String cleanPath = (path != null && path.startsWith("/")) ? path : "/" + (path != null ? path : "");
        return raw + cleanPath;
    }

    /**
     * Diagnoses a wrong answer. Screening order matters: the child's answer is checked for distress before
     * anything else, and a distress signal is returned as a blocked result with {@code pauseSession=true}.
     *
     * <p>Names are scrubbed at egress only. Local classification sees the answer as written; everything sent
     * to ai-service has the child's nickname removed (unless it is the item's own vocabulary) and every
     * prompt field (answer key and skill included) is PII-scrubbed and delimiter-escaped. The nickname itself
     * is never sent.</p>
     */
    public DiagnosticResult diagnoseAdaptiveMistake(
            String questionText,
            String submittedAnswer,
            String correctAnswer,
            String skillName,
            String ageBand,
            List<String> knownNames) {
        AiGuardrailService g = guardrail();
        String safeAge = AiGuardrailService.normalizeAgeBand(ageBand);
        String safeSkill = skillName != null ? skillName.trim() : "";

        // Authored curriculum text: no distress screening, no name scrubbing.
        AiGuardrailService.GuardrailCheckResult qGuard =
                g.guardAndScrubInput(questionText, null, true, false, questionText, correctAnswer);
        if (qGuard.blocked()) {
            return DiagnosticResult.blocked(qGuard, safeSkill);
        }
        // The child's words: distress first. Names are kept for local analysis.
        AiGuardrailService.GuardrailCheckResult aGuard =
                g.guardAndScrubInput(submittedAnswer, null, true, true, questionText, correctAnswer);
        if (aGuard.blocked()) {
            return DiagnosticResult.blocked(aGuard, safeSkill);
        }

        String localQ = qGuard.sanitizedText();
        String localSub = aGuard.sanitizedText();
        String safeCorr = correctAnswer != null ? correctAnswer.trim() : "";

        String fallbackReason = "EMPTY_RESPONSE";
        Object fallbackDetail = "non-2xx or empty body";
        try {
            String url = buildEndpointUrl("/adaptive/diagnose-mistake");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("questionText", g.promptSafe(localQ, knownNames, questionText, correctAnswer));
            payload.put("submittedAnswer", g.promptSafe(localSub, knownNames, questionText, correctAnswer));
            payload.put("correctAnswer", g.promptSafe(safeCorr, knownNames, questionText, correctAnswer));
            payload.put("skillName", g.promptSafe(safeSkill, knownNames, questionText, correctAnswer));
            payload.put("ageBand", safeAge);

            ResponseEntity<JsonNode> response = restTemplate.postForEntity(
                    url, g.signedJson("/adaptive/diagnose-mistake", payload, objectMapper), JsonNode.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode body = response.getBody();
                if ("GUARDRAIL_BLOCKED".equalsIgnoreCase(body.path("status").asText())) {
                    return blockedFromAiService(body, safeSkill);
                }
                if ("CORRECT".equalsIgnoreCase(body.path("status").asText())) {
                    return DiagnosticResult.answerIsCorrect(safeSkill);
                }
                String tier = body.path("tier").asText("PYTHON_AI");
                // Model output is held to the band's reading level; curated hints are not rewritten.
                String safeHint = g.enforceChildSafeOutput(body.path("gentleHint").asText(""), true, safeCorr, safeAge,
                        "TIER_1_GEMINI".equals(tier));
                String microSkill = body.path("isolatedMicroSkill").asText(safeSkill);
                if (AiGuardrailService.answerLeaks(microSkill, safeCorr)) {
                    microSkill = safeSkill; // shown to the child
                }
                return new DiagnosticResult(
                        false,
                        null,
                        body.path("misconceptionTag").asText("CONCEPT_PRACTICE_NEEDED"),
                        AiGuardrailService.parentSafeText(body.path("whyItHappened").asText("")),
                        microSkill,
                        safeHint,
                        tier,
                        body.path("llmCalled").asBoolean(false)
                ).withConfidence(body.path("confidence").asDouble(0.0))
                        .withProbe(readProbe(body.path("probe")))
                        .withUsage(
                                body.path("promptTokens").asInt(0),
                                body.path("completionTokens").asInt(0),
                                body.path("model").isMissingNode() || body.path("model").isNull()
                                        ? null : body.path("model").asText(null));
            }
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode().value() == 422) {
                return blockedFromAiService(readJson(ex.getResponseBodyAsString()), safeSkill);
            }
            fallbackReason = fallbackReason(ex);
            fallbackDetail = ex.getStatusCode();
        } catch (Exception e) {
            fallbackReason = fallbackReason(e);
            fallbackDetail = e.getMessage();
        }

        recordFallback("adaptive/diagnose-mistake", fallbackReason, fallbackDetail);
        return diagnoseLocallyDeterministic(localQ, localSub, safeCorr, safeSkill, safeAge, g);
    }

    private JsonNode readJson(String raw) {
        try {
            return raw == null || raw.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(raw);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    /** A block decided by ai-service (422 or status GUARDRAIL_BLOCKED), preserving distress escalation. */
    private DiagnosticResult blockedFromAiService(JsonNode body, String skillName) {
        String reason = body.path("reasonCode").asText("GUARDRAIL_BLOCKED");
        if (AiGuardrailService.REASON_CHILD_DISTRESS.equals(reason) || body.path("pauseSession").asBoolean(false)) {
            return DiagnosticResult.blocked(AiGuardrailService.GuardrailCheckResult.distress(), skillName);
        }
        String message = body.path("gentleHint").asText("Let's stick to reading, writing, and math practice on MySlate!");
        return DiagnosticResult.blocked(AiGuardrailService.GuardrailCheckResult.blocked(reason, message), skillName);
    }

    /**
     * Tier-0 fallback on the shared rule table ({@link K3MisconceptionClassifier}), used when ai-service is
     * unavailable. Same tags, confidences and hints as ai-service: both read the same rule file.
     */
    DiagnosticResult diagnoseLocallyDeterministic(
            String questionText,
            String submittedAnswer,
            String correctAnswer,
            String skillName,
            String ageBand,
            AiGuardrailService g) {
        K3MisconceptionClassifier classifier = K3MisconceptionClassifier.shared();
        K3MisconceptionClassifier.Classification c = classifier.classify(questionText, submittedAnswer, correctAnswer, skillName);
        if (c != null && c.correct()) {
            return DiagnosticResult.answerIsCorrect(skillName);
        }
        if (c == null) {
            c = classifier.fallback(submittedAnswer, skillName);
        }
        return new DiagnosticResult(false, null, c.misconceptionTag(), c.parentReason(), c.microSkill(),
                g.enforceChildSafeOutput(c.childHint(), true, correctAnswer, ageBand),
                "JAVA_DETERMINISTIC", false, false, c.confidence(), childSafeProbe(c.probe(), ageBand, g));
    }

    /** The probe question goes to the child; each resolution hint is checked against the probe's own answer. */
    private static K3MisconceptionClassifier.Probe childSafeProbe(K3MisconceptionClassifier.Probe probe, String ageBand,
                                                                AiGuardrailService g) {
        if (probe == null) return null;
        Map<String, K3MisconceptionClassifier.Candidate> safe = new LinkedHashMap<>();
        probe.candidates().forEach((tag, cand) -> safe.put(tag, new K3MisconceptionClassifier.Candidate(cand.answer(),
                cand.confidence(), cand.parentReason(), g.enforceChildSafeOutput(cand.childHint(), true, probe.correctAnswer(), ageBand))));
        return new K3MisconceptionClassifier.Probe(probe.questionText(), probe.correctAnswer(), safe);
    }

    /** Reads the probe ai-service attached to an ambiguous diagnosis; null when absent or malformed. */
    private static K3MisconceptionClassifier.Probe readProbe(JsonNode node) {
        if (node == null || !node.isObject() || !node.path("questionText").isTextual()
                || !node.path("correctAnswer").isTextual() || !node.path("candidates").isObject()) {
            return null;
        }
        Map<String, K3MisconceptionClassifier.Candidate> candidates = new LinkedHashMap<>();
        node.path("candidates").fields().forEachRemaining(e -> {
            JsonNode c = e.getValue();
            candidates.put(e.getKey(), new K3MisconceptionClassifier.Candidate(c.path("answer").asText(),
                    c.path("confidence").asDouble(0.0), c.path("parentReason").asText(""), c.path("childHint").asText("")));
        });
        return candidates.size() >= 2
                ? new K3MisconceptionClassifier.Probe(node.path("questionText").asText(), node.path("correctAnswer").asText(), candidates)
                : null;
    }

    /**
     * @param whyItHappened parent-facing explanation; it may name the target word, so it is never sent to the child
     * @param pauseSession  true for child distress: the session must stop and the parent be alerted
     * @param confidence    how sure the classifier is of {@code misconceptionTag} (0-1); a repeated tag at
     *                      high confidence isolates the skill after a single miss (Step 3.2)
     */
    public record DiagnosticResult(
            boolean blocked,
            String reasonCode,
            String misconceptionTag,
            String whyItHappened,
            String isolatedMicroSkill,
            String gentleHint,
            String tier,
            boolean llmCalled,
            boolean pauseSession,
            double confidence,
            K3MisconceptionClassifier.Probe probe,
            int promptTokens,
            int completionTokens,
            String model) {

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled,
                                boolean pauseSession, double confidence, K3MisconceptionClassifier.Probe probe) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled,
                    pauseSession, confidence, probe, 0, 0, null);
        }

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled,
                                boolean pauseSession, double confidence) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled,
                    pauseSession, confidence, null, 0, 0, null);
        }

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled,
                                boolean pauseSession) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled,
                    pauseSession, 0.0, null, 0, 0, null);
        }

        /** 4.2: the classifier found the answer right, so there is no misconception to report. */
        public static DiagnosticResult answerIsCorrect(String skillName) {
            return new DiagnosticResult(false, null, null, "", skillName, "", "TIER_0_DETERMINISTIC", false, false, 1.0);
        }

        public boolean answerCorrect() {
            return !blocked && misconceptionTag == null;
        }

        public DiagnosticResult withProbe(K3MisconceptionClassifier.Probe value) {
            return new DiagnosticResult(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill,
                    gentleHint, tier, llmCalled, pauseSession, confidence, value, promptTokens, completionTokens, model);
        }

        public DiagnosticResult withUsage(int prompt, int completion, String modelName) {
            return new DiagnosticResult(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill,
                    gentleHint, tier, llmCalled, pauseSession, confidence, probe,
                    Math.max(0, prompt), Math.max(0, completion), modelName);
        }

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled, false);
        }

        public DiagnosticResult withConfidence(double value) {
            return new DiagnosticResult(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill,
                    gentleHint, tier, llmCalled, pauseSession, Math.max(0.0, Math.min(1.0, value)), probe,
                    promptTokens, completionTokens, model);
        }

        public static DiagnosticResult blocked(String reasonCode, String safeMessage, String skillName) {
            return blocked(AiGuardrailService.GuardrailCheckResult.blocked(reasonCode, safeMessage), skillName);
        }

        public static DiagnosticResult blocked(AiGuardrailService.GuardrailCheckResult guard, String skillName) {
            String skill = skillName != null && skillName != null && !skillName.isBlank() ? skillName : "Focused Practice";
            return new DiagnosticResult(true, guard.reasonCode(), "GUARDRAIL_BLOCKED", guard.reasonCode(),
                    skill, guard.safeMessage(), "GUARDRAIL_BLOCKED", false, guard.pauseSession());
        }

        public boolean childDistress() {
            return AiGuardrailService.REASON_CHILD_DISTRESS.equals(reasonCode);
        }
    }
}
