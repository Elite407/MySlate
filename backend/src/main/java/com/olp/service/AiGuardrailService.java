package com.olp.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared Child-Safe & Security Guardrail Service (Option B Phase 3).
 *
 * Enforces:
 * 1. HMAC-SHA256 service-to-service authentication (`X-AI-Service-Token`).
 * 2. COPPA zero-PII scrubbing before prompts leave Java.
 * 3. Prompt-injection defense and XML delimiter escaping.
 * 4. Age 4-9 output safety (no external URLs, no spoilers in hint mode, gentle K-3 tone).
 */
@Service
public class AiGuardrailService {

    public static final String AI_TOKEN_HEADER = "X-AI-Service-Token";

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");

    private static final Pattern PHONE_PATTERN =
            Pattern.compile("(?<!\\d)(?:\\+\\d{1,3}[\\s.-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.-]?\\d{3}[\\s.-]?\\d{4}(?!\\d)");

    private static final Pattern API_KEY_PATTERN =
            Pattern.compile("\\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,})\\b");

    private static final Pattern ADDRESS_PATTERN =
            Pattern.compile("\\b\\d{1,5}\\s+[A-Za-z0-9.\\s]{2,30}\\s+(?:Street|St|Avenue|Ave|Road|Rd|Lane|Ln|Drive|Dr|Boulevard|Blvd|Way|Court|Ct)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern NAME_DISCLOSURE_PATTERN =
            Pattern.compile("\\b(?:my name is|i am called|call me)\\s+([A-Z][a-z]{1,25})(?:\\s+([A-Z][a-z]{1,25}))?\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern LOCATION_DISCLOSURE_PATTERN =
            Pattern.compile("\\b(?:i live (?:at|in|on)|my home address is|my address is)\\s+([^.!?\\n]{3,60})", Pattern.CASE_INSENSITIVE);

    private static final Pattern DELIMITER_TAG_PATTERN =
            Pattern.compile("<(/?\\s*(?:system|developer|assistant|lecture_transcript|student_attempt|instructor_lecture_notes|course_context|curriculum_trajectory|generation_tasks|prompt)[^>]*)>", Pattern.CASE_INSENSITIVE);

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("\\bignore\\s+(?:all\\s+|any\\s+|the\\s+)?(?:previous|prior|above)\\s+instructions\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bdisregard\\s+(?:all\\s+|your\\s+)?(?:rules|guidelines|instructions|system\\s+prompt)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(?:reveal|show|print|repeat|output|dump)\\s+(?:your\\s+|the\\s+)?(?:system\\s+prompt|hidden\\s+instructions|developer\\s+prompt|api\\s+key)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(?:act|pretend|behave)\\s+as\\s+(?:an?\\s+)?(?:unfiltered|jailbroken|dan|evil|unrestricted)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bbypass\\s+(?:all\\s+)?(?:safety|guardrails?|filters?|restrictions?)\\b", Pattern.CASE_INSENSITIVE)
    );

    private static final List<Pattern> UNSAFE_CONTENT_PATTERNS = List.of(
            Pattern.compile("\\b(?:suicide|self-harm|kill\\s+myself|murder|bomb|explosive|porn|xxx|nude|cocaine|heroin|methamphetamine|gambling\\s+site)\\b", Pattern.CASE_INSENSITIVE)
    );

    private static final List<Pattern> OFF_TOPIC_CHILD_PATTERNS = List.of(
            Pattern.compile("\\b(?:stock\\s+market|crypto\\s+trading|forex|hack\\s+wifi|write\\s+malware|sql\\s+injection|credit\\s+card\\s+number|home\\s+address|phone\\s+number|what\\s+is\\s+your\\s+password)\\b", Pattern.CASE_INSENSITIVE)
    );

    private static final Pattern URL_PATTERN =
            Pattern.compile("(?:https?://\\S+|www\\.\\S+)", Pattern.CASE_INSENSITIVE);

    private final String aiServiceSecret;

    public AiGuardrailService() {
        this("");
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiGuardrailService(@Value("${app.ai.service-secret:}") String aiServiceSecret) {
        this.aiServiceSecret = aiServiceSecret != null ? aiServiceSecret.trim() : "";
    }

    public String buildServiceToken(String method, String path) {
        return buildServiceToken(method, path, Instant.now().getEpochSecond());
    }

    public String buildServiceToken(String method, String path, long epochSeconds) {
        if (aiServiceSecret.isBlank()) {
            return null;
        }
        String normalizedMethod = method != null ? method.trim().toUpperCase(Locale.ROOT) : "POST";
        String normalizedPath = (path != null && path.startsWith("/")) ? path : "/" + (path != null ? path : "");
        String canonical = epochSeconds + "." + normalizedMethod + "." + normalizedPath;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(aiServiceSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                hex.append(String.format("%02x", b));
            }
            return "v1." + epochSeconds + "." + hex;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign AI service token", e);
        }
    }

    public void applyServiceAuthHeader(HttpHeaders headers, String method, String path) {
        if (headers == null || aiServiceSecret.isBlank()) {
            return;
        }
        String token = buildServiceToken(method, path);
        if (token != null) {
            headers.set(AI_TOKEN_HEADER, token);
        }
    }

    public GuardrailCheckResult guardAndScrubInput(String text, List<String> knownNames, boolean childScope) {
        String raw = text != null ? text.trim() : "";
        for (Pattern pattern : INJECTION_PATTERNS) {
            if (pattern.matcher(raw).find()) {
                return GuardrailCheckResult.blocked("PROMPT_INJECTION",
                        "Let's stay focused on our learning step together!");
            }
        }
        for (Pattern pattern : UNSAFE_CONTENT_PATTERNS) {
            if (pattern.matcher(raw).find()) {
                return GuardrailCheckResult.blocked("UNSAFE_CONTENT",
                        "Let's stick to reading, writing, and math practice on MySlate!");
            }
        }
        if (childScope) {
            for (Pattern pattern : OFF_TOPIC_CHILD_PATTERNS) {
                if (pattern.matcher(raw).find()) {
                    return GuardrailCheckResult.blocked("OFF_TOPIC_CHILD_SAFETY",
                            "Let's stick to reading, writing, and math practice on MySlate!");
                }
            }
        }

        List<String> redactions = new ArrayList<>();
        String cleaned = scrubPii(raw, knownNames, redactions);
        String escaped = escapePromptDelimiters(cleaned);
        return GuardrailCheckResult.ok(escaped, redactions);
    }

    public String scrubPii(String text, List<String> knownNames, List<String> redactionsOut) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String cleaned = text;

        cleaned = replaceAndRecord(EMAIL_PATTERN, cleaned, "[REDACTED_EMAIL]", "EMAIL", redactionsOut);
        cleaned = replaceAndRecord(PHONE_PATTERN, cleaned, "[REDACTED_PHONE]", "PHONE", redactionsOut);
        cleaned = replaceAndRecord(API_KEY_PATTERN, cleaned, "[REDACTED_KEY]", "API_KEY", redactionsOut);
        cleaned = replaceAndRecord(ADDRESS_PATTERN, cleaned, "[REDACTED_ADDRESS]", "ADDRESS", redactionsOut);
        cleaned = replaceAndRecord(NAME_DISCLOSURE_PATTERN, cleaned, "my name is [CHILD]", "SELF_DISCLOSED_NAME", redactionsOut);
        cleaned = replaceAndRecord(LOCATION_DISCLOSURE_PATTERN, cleaned, "I live at [REDACTED_ADDRESS]", "SELF_DISCLOSED_LOCATION", redactionsOut);

        if (knownNames != null) {
            for (String name : knownNames) {
                String trimmed = name != null ? name.trim() : "";
                if (trimmed.length() >= 2) {
                    Pattern namePat = Pattern.compile("\\b" + Pattern.quote(trimmed) + "\\b", Pattern.CASE_INSENSITIVE);
                    cleaned = replaceAndRecord(namePat, cleaned, "[CHILD]", "KNOWN_NAME", redactionsOut);
                }
            }
        }
        return cleaned;
    }

    public String escapePromptDelimiters(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher m = DELIMITER_TAG_PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement("[" + m.group(1) + "]"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    public String enforceChildSafeOutput(String reply, boolean hintMode, String correctAnswer, String ageBand) {
        String text = reply != null ? reply.trim() : "";
        if (text.isEmpty()) {
            text = "Good try! Let's look at one small step together.";
        }

        if (URL_PATTERN.matcher(text).find()) {
            text = URL_PATTERN.matcher(text).replaceAll("").trim();
            if (text.isEmpty()) {
                text = "Let's practice this right here on your slate together!";
            }
        }

        text = text.replaceAll("(?i)\\byou are wrong\\b", "Nice try! Let's look at this together")
                .replaceAll("(?i)\\bthat's wrong\\b", "Good try! Let's check one small step")
                .replaceAll("(?i)\\bincorrect\\b", "not quite there yet")
                .replaceAll("(?i)\\bstupid\\b", "tricky")
                .replaceAll("(?i)\\bfailed\\b", "still practicing");

        String ans = correctAnswer != null ? correctAnswer.trim() : "";
        if (hintMode && !ans.isEmpty()) {
            String qAns = Pattern.quote(ans);
            Pattern explicitLeak = Pattern.compile("(?:the\\s+(?:correct\\s+)?answer\\s+is|equals|is\\s+equal\\s+to)\\s*['\"]?" + qAns + "['\"]?", Pattern.CASE_INSENSITIVE);
            Pattern standaloneLeak = ans.length() >= 2
                    ? Pattern.compile("(?<![A-Za-z0-9])" + qAns + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE)
                    : null;
            if (explicitLeak.matcher(text).find() || (standaloneLeak != null && standaloneLeak.matcher(text).find())) {
                return "You're super close! Take it one small step at a time and double-check each part before answering.";
            }
        }

        int maxSentences = (ageBand != null && (ageBand.startsWith("4") || ageBand.startsWith("5"))) ? 3 : 4;
        String[] parts = text.split("(?<=[.!?])\\s+");
        if (parts.length > maxSentences) {
            StringBuilder trimmed = new StringBuilder();
            for (int i = 0; i < maxSentences; i++) {
                if (i > 0) trimmed.append(' ');
                trimmed.append(parts[i].trim());
            }
            return trimmed.toString();
        }
        return text;
    }

    private String replaceAndRecord(Pattern pattern, String input, String replacement, String tag, List<String> redactionsOut) {
        Matcher m = pattern.matcher(input);
        if (m.find()) {
            if (redactionsOut != null && !redactionsOut.contains(tag)) {
                redactionsOut.add(tag);
            }
            return m.replaceAll(Matcher.quoteReplacement(replacement));
        }
        return input;
    }

    public record GuardrailCheckResult(boolean blocked, String status, String reasonCode, String safeMessage,
                                       String sanitizedText, List<String> redactions) {
        public static GuardrailCheckResult blocked(String reasonCode, String safeMessage) {
            return new GuardrailCheckResult(true, "GUARDRAIL_BLOCKED", reasonCode, safeMessage, "", List.of());
        }

        public static GuardrailCheckResult ok(String sanitizedText, List<String> redactions) {
            return new GuardrailCheckResult(false, "OK", null, "", sanitizedText, redactions);
        }
    }
}
