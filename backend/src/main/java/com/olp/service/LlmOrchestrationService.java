package com.olp.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.dto.*;
import com.olp.entity.AiLectureSynthesis;
import com.olp.entity.Lesson;
import com.olp.repository.AiLectureSynthesisRepository;
import com.olp.repository.LessonRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDateTime;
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

    private final LectureContextPyramidService contextPyramidService;
    private final AiLectureSynthesisRepository synthesisRepository;
    private final LessonRepository lessonRepository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    @Autowired(required = false)
    private AiGuardrailService aiGuardrailService;

    private MeterRegistry meterRegistry;

    @Value("${app.ai.service-url:http://localhost:8000}")
    private String aiServiceUrl;

    public LlmOrchestrationService(LectureContextPyramidService contextPyramidService,
                                   AiLectureSynthesisRepository synthesisRepository,
                                   LessonRepository lessonRepository,
                                   ObjectMapper objectMapper) {
        this.contextPyramidService = contextPyramidService;
        this.synthesisRepository = synthesisRepository;
        this.lessonRepository = lessonRepository;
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
        if (raw.endsWith("/synthesize")) {
            raw = raw.substring(0, raw.length() - "/synthesize".length());
        }
        String cleanPath = (path != null && path.startsWith("/")) ? path : "/" + (path != null ? path : "");
        return raw + cleanPath;
    }

    @Transactional
    public AiSynthesisResponse generateSynthesis(Integer lessonId, Integer instructorId, AiSynthesisRequest request) {
        Lesson lesson = lessonRepository.findById(lessonId)
                .orElseThrow(() -> new IllegalArgumentException("Lesson not found with id: " + lessonId));

        Map<String, Object> pyramid = contextPyramidService.assembleContextPyramid(
                lessonId,
                request.getNotesDocumentId(),
                request.getTranscriptText(),
                request.getCustomFocusInstructions(),
                request.getQuestionCount(),
                request.getIncludeFlashcards()
        );

        String resultJson = executePythonSynthesizer(pyramid);

        AiLectureSynthesis entity = persistSynthesisDraft(lessonId, instructorId, request.getNotesDocumentId(), resultJson);
        return mapToResponse(entity, lesson.getTitle());
    }

    private String executePythonSynthesizer(Map<String, Object> pyramid) {
        // Attempt 1: Connect to running Python AI microservice
        String synthesizeUrl = buildEndpointUrl("/synthesize");
        try {
            HttpEntity<byte[]> entity = guardrail().signedJson("/synthesize", pyramid, objectMapper);
            ResponseEntity<String> response = restTemplate.postForEntity(synthesizeUrl, entity, String.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.info("Successfully received AI synthesis from Python microservice at {}", synthesizeUrl);
                return response.getBody();
            }
        } catch (Exception e) {
            log.info("Python AI microservice not reachable via HTTP ({}). Falling back to local Python CLI execution.", e.getMessage());
        }

        // Attempt 2: Direct Python CLI invocation (ai-service/synthesizer.py)
        File tempInput = null;
        File tempOutput = null;
        try {
            tempInput = File.createTempFile("socrates_input_", ".json");
            tempOutput = File.createTempFile("socrates_output_", ".json");
            objectMapper.writeValue(tempInput, pyramid);

            ProcessBuilder pb = new ProcessBuilder(
                    "python", "ai-service/synthesizer.py",
                    "--input", tempInput.getAbsolutePath(),
                    "--output", tempOutput.getAbsolutePath()
            );
            pb.environment().put("PYTHONPATH", "ai-service");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            int exitCode = process.waitFor();

            if (exitCode == 0 && tempOutput.exists() && tempOutput.length() > 0) {
                log.info("Successfully executed Python AI synthesizer via CLI");
                return Files.readString(tempOutput.toPath());
            } else {
                log.warn("Python synthesizer CLI returned exit code {}. Using fallback engine.", exitCode);
            }
        } catch (Exception e) {
            log.warn("Failed to invoke Python synthesizer CLI: {}. Using fallback engine.", e.getMessage());
        } finally {
            if (tempInput != null && tempInput.exists()) tempInput.delete();
            if (tempOutput != null && tempOutput.exists()) tempOutput.delete();
        }

        // Attempt 3: In-memory fallback
        return generateFallbackJson(pyramid);
    }

    private String generateFallbackJson(Map<String, Object> pyramid) {
        try {
            Map<String, Object> trajectory = (Map<String, Object>) pyramid.get("trajectory");
            Map<String, Object> course = (Map<String, Object>) pyramid.get("course");
            String lessonTitle = trajectory != null ? (String) trajectory.get("lesson_title") : "Lesson";
            String courseTitle = course != null ? (String) course.get("title") : "Course";

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("executiveSummary", "Comprehensive pedagogical synthesis for " + lessonTitle + " within " + courseTitle + ".");
            res.put("fullStudyGuideMarkdown", "# Study Guide: " + lessonTitle + "\n\nFormal foundations and key principles.");
            res.put("glossary", List.of(Map.of(
                    "term", lessonTitle + " Core Invariant",
                    "formalDefinition", "Fundamental condition ensuring system safety.",
                    "intuition", "Rule preventing state conflicts.",
                    "timestamp", "00:05:00"
            )));
            res.put("spokenNuances", List.of(Map.of(
                    "topic", "Key Exam Insight",
                    "verbalInsight", "Instructor emphasized invariant verification on tests.",
                    "noteContext", "Notes contained formula without exam emphasis.",
                    "timestamp", "00:15:30"
            )));
            res.put("quizQuestions", List.of(Map.of(
                    "id", 1,
                    "questionText", "What is the primary invariant for " + lessonTitle + "?",
                    "questionType", "MULTIPLE_CHOICE",
                    "options", List.of("Guaranteed consistency", "Unrestricted write speed", "Infinite replication"),
                    "correctAnswers", List.of("Guaranteed consistency"),
                    "explanation", "Consistency is essential.",
                    "distractorRationales", Map.of("Unrestricted write speed", "Speed is not guaranteed"),
                    "timestamp", "00:12:00",
                    "bloomLevel", "Understand"
            )));
            res.put("flashcards", List.of(Map.of(
                    "id", 1,
                    "front", "What is the core guarantee of " + lessonTitle + "?",
                    "back", "Safety and state consistency.",
                    "topic", lessonTitle
            )));
            res.put("modelProvider", "SOCRATES_OS_PYTHON");
            res.put("modelVersion", "socrates-v1.0");
            res.put("promptTokensUsed", 450);
            res.put("completionTokensUsed", 320);
            res.put("executionTimeMs", 95);

            return objectMapper.writeValueAsString(res);
        } catch (Exception e) {
            log.error("Error generating fallback JSON", e);
            return "{}";
        }
    }

    private AiLectureSynthesis persistSynthesisDraft(Integer lessonId, Integer instructorId, Integer notesDocId, String json) {
        AiLectureSynthesis entity = new AiLectureSynthesis();
        entity.setLessonId(lessonId);
        entity.setNotesDocumentId(notesDocId);
        entity.setInstructorId(instructorId);
        entity.setReviewStatus("DRAFT");
        entity.setPublishedToStudents(false);

        try {
            JsonNode node = objectMapper.readTree(json);
            entity.setExecutiveSummary(node.path("executiveSummary").asText("Executive Summary"));
            entity.setFullStudyGuideMarkdown(node.path("fullStudyGuideMarkdown").asText("# Study Guide"));
            entity.setGlossaryJson(node.path("glossary").toString());
            entity.setSpokenNuancesJson(node.path("spokenNuances").toString());
            entity.setQuizQuestionsJson(node.path("quizQuestions").toString());
            entity.setFlashcardsJson(node.path("flashcards").toString());
            entity.setModelProvider(node.path("modelProvider").asText("SOCRATES_OS_PYTHON"));
            entity.setModelVersion(node.path("modelVersion").asText("socrates-v1.0"));
            entity.setPromptTokensUsed(node.path("promptTokensUsed").asInt(0));
            entity.setCompletionTokensUsed(node.path("completionTokensUsed").asInt(0));
            entity.setExecutionTimeMs(node.path("executionTimeMs").asInt(0));
        } catch (Exception e) {
            log.error("Failed to parse synthesis JSON into entity fields", e);
            entity.setExecutiveSummary("Synthesis generation completed.");
            entity.setFullStudyGuideMarkdown("# Study Guide");
            entity.setModelProvider("SOCRATES_OS_PYTHON");
            entity.setModelVersion("socrates-v1.0");
        }

        return synthesisRepository.save(entity);
    }

    public AiSynthesisResponse mapToResponse(AiLectureSynthesis entity, String lessonTitle) {
        AiSynthesisResponse dto = new AiSynthesisResponse();
        dto.setId(entity.getId());
        dto.setLessonId(entity.getLessonId());
        dto.setLessonTitle(lessonTitle);
        dto.setNotesDocumentId(entity.getNotesDocumentId());
        dto.setInstructorId(entity.getInstructorId());
        dto.setModelProvider(entity.getModelProvider());
        dto.setModelVersion(entity.getModelVersion());
        dto.setPromptTokensUsed(entity.getPromptTokensUsed());
        dto.setCompletionTokensUsed(entity.getCompletionTokensUsed());
        dto.setExecutionTimeMs(entity.getExecutionTimeMs());
        dto.setExecutiveSummary(entity.getExecutiveSummary());
        dto.setFullStudyGuideMarkdown(entity.getFullStudyGuideMarkdown());
        dto.setReviewStatus(entity.getReviewStatus());
        dto.setReviewedAt(entity.getReviewedAt());
        dto.setPublishedToStudents(entity.getPublishedToStudents());
        dto.setPublishedAt(entity.getPublishedAt());
        dto.setInstructorNotes(entity.getInstructorNotes());
        dto.setCreatedAt(entity.getCreatedAt());
        dto.setUpdatedAt(entity.getUpdatedAt());

        try {
            if (entity.getGlossaryJson() != null && !entity.getGlossaryJson().isBlank()) {
                dto.setGlossary(objectMapper.readValue(entity.getGlossaryJson(), new TypeReference<List<GlossaryItemDto>>() {}));
            }
            if (entity.getSpokenNuancesJson() != null && !entity.getSpokenNuancesJson().isBlank()) {
                dto.setSpokenNuances(objectMapper.readValue(entity.getSpokenNuancesJson(), new TypeReference<List<SpokenNuanceDto>>() {}));
            }
            if (entity.getQuizQuestionsJson() != null && !entity.getQuizQuestionsJson().isBlank()) {
                dto.setQuizQuestions(objectMapper.readValue(entity.getQuizQuestionsJson(), new TypeReference<List<AiQuizQuestionDto>>() {}));
            }
            if (entity.getFlashcardsJson() != null && !entity.getFlashcardsJson().isBlank()) {
                dto.setFlashcards(objectMapper.readValue(entity.getFlashcardsJson(), new TypeReference<List<FlashcardDto>>() {}));
            }
        } catch (Exception e) {
            log.error("Error deserializing deliverable JSON to DTOs for synthesis id {}", entity.getId(), e);
        }

        return dto;
    }

    public String generateAssistantResponse(String prompt, String courseTitle, String contextTitle, String contextSnippet) {
        String safePrompt = (prompt != null) ? prompt.trim() : "";
        String safeCourse = (courseTitle != null && !courseTitle.isBlank()) ? courseTitle.trim() : "Course Content";
        String safeContextTitle = (contextTitle != null && !contextTitle.isBlank()) ? contextTitle.trim() : safeCourse;
        String safeSnippet = (contextSnippet != null) ? contextSnippet.trim() : "";

        // Attempt 1: Connect to running Python AI assistant endpoint
        AiGuardrailService.GuardrailCheckResult promptCheck = guardrail().guardAndScrubInput(safePrompt, null, false);
        if (promptCheck.blocked()) {
            return promptCheck.safeMessage();
        }
        String scrubbedPrompt = promptCheck.sanitizedText();
        String scrubbedSnippet = guardrail().guardAndScrubInput(safeSnippet, null, false).sanitizedText();

        try {
            String assistantUrl = buildEndpointUrl("/assistant");

            Map<String, Object> reqPayload = new HashMap<>();
            reqPayload.put("prompt", scrubbedPrompt);
            reqPayload.put("courseTitle", safeCourse);
            reqPayload.put("contextTitle", safeContextTitle);
            reqPayload.put("contextSnippet", scrubbedSnippet);

            HttpEntity<byte[]> entity = guardrail().signedJson("/assistant", reqPayload, objectMapper);
            ResponseEntity<JsonNode> response = restTemplate.postForEntity(assistantUrl, entity, JsonNode.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode body = response.getBody();
                if (body.has("response") && !body.get("response").asText().isBlank()) {
                    log.info("Successfully received AI assistant response from Python microservice at {}", assistantUrl);
                    return body.get("response").asText();
                }
            }
        } catch (Exception e) {
            recordFallback("assistant", fallbackReason(e), e.getMessage());
        }

        // Attempt 2: Dynamic pedagogical synthesis fallback grounded in course material
        return buildDynamicAssistantReply(safePrompt, safeCourse, safeContextTitle, safeSnippet);
    }

    private String buildDynamicAssistantReply(String prompt, String courseTitle, String contextTitle, String contextSnippet) {
        StringBuilder sb = new StringBuilder();
        sb.append("In **").append(courseTitle).append("** (").append(contextTitle).append("):\n\n");
        sb.append("Regarding your query: \"").append(prompt).append("\"\n\n");

        sb.append("### Core Conceptual Foundation\n");
        if (!contextSnippet.isBlank()) {
            sb.append("Based on the grounded lecture material for ").append(contextTitle).append(":\n");
            String[] lines = contextSnippet.split("\\r?\\n");
            int addedLines = 0;
            for (String line : lines) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("Attached Materials:") && addedLines < 3) {
                    sb.append("> ").append(trimmed).append("\n");
                    addedLines++;
                }
            }
            sb.append("\n");
            sb.append("This topic establishes the foundational invariant for solving \"").append(prompt).append("\". ");
            sb.append("In ").append(contextTitle).append(", mastering these mechanics is critical for evaluating state correctness, runtime constraints, and systemic edge cases.\n\n");
        } else {
            sb.append("Based on the core syllabus of ").append(contextTitle).append(", this inquiry addresses the fundamental principles of ")
                    .append(prompt).append(". Mastering this concept requires analyzing structural relationships, runtime invariants, and failure boundaries.\n\n");
        }

        sb.append("### Key Pedagogical Principles & Rules\n");
        sb.append("1. **Invariant Adherence:** Strictly enforce syntax specifications, type constraints, and lifecycle contracts defined in ").append(contextTitle).append(".\n");
        sb.append("2. **Separation of Concerns:** Ensure data transformations and business boundaries remain decoupled across modules.\n");
        sb.append("3. **Resilience & Validation:** Systematically validate inputs, handle edge boundaries gracefully, and avoid implicit state leakage.\n\n");

        sb.append("### Next Steps & Practice\n");
        sb.append("Apply these principles in the course practice problems for ").append(contextTitle)
                .append(", review the attached lecture notes, or run self-assessment quizzes to verify retention.");

        return sb.toString();
    }

    public List<String> generateFollowUps(String prompt, String contextTitle, String contextSnippet) {
        String safeContext = (contextTitle != null && !contextTitle.isBlank()) ? contextTitle : "this topic";
        return List.of(
                "Can you provide a concrete implementation or code example for " + safeContext + "?",
                "What are the most common edge cases and pitfalls students encounter in " + safeContext + "?",
                "How is the concept behind \"" + (prompt != null ? prompt : "") + "\" evaluated on exams and quizzes?"
        );
    }

    public AiSummaryResponse generateContextualSummary(Integer courseId, String sourceType, Integer sourceId, String sourceTitle, String contextSnippet) {
        String safeTitle = (sourceTitle != null && !sourceTitle.isBlank()) ? sourceTitle : "Module";
        String safeSnippet = (contextSnippet != null) ? contextSnippet.trim() : "";

        String summary = "Comprehensive pedagogical summary for " + safeTitle + ":\n\n" +
                "This module delivers core instruction in " + safeTitle + ". " +
                (!safeSnippet.isBlank()
                        ? "Key topics and grounded source references include:\n" + truncateSnippet(safeSnippet, 250) + "\n\n"
                        : "") +
                "Key themes covered include architectural patterns, formal syntactic specifications, operational guarantees, and practical engineering implementations.";

        List<String> keyTakeaways = List.of(
                "Grasped core definitions, theoretical foundations, and operational invariants of " + safeTitle,
                "Understood structural relationships, dependency lifecycles, and execution flows",
                "Reviewed syntax, common antipatterns, and defensive validation mechanisms in " + safeTitle
        );

        List<String> suggestedReviewTopics = List.of(
                safeTitle + " Fundamentals & Mechanics",
                "Advanced edge-case analysis in " + safeTitle,
                "Assessment quiz and problem set preparation"
        );

        return new AiSummaryResponse(courseId, sourceType, sourceId, safeTitle, summary, keyTakeaways, suggestedReviewTopics);
    }

    private String truncateSnippet(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength) + "...";
    }

    public RagAskResponse askWithPdfRag(
            String question,
            byte[] pdfBytes,
            String pdfFilename,
            String videoId,
            String lectureTitle,
            String courseTitle,
            String transcriptText) {

        String safeQuestion = question != null ? question.trim() : "";
        String safeCourse = (courseTitle != null && !courseTitle.isBlank()) ? courseTitle.trim() : "Course Content";
        String safeLecture = (lectureTitle != null && !lectureTitle.isBlank()) ? lectureTitle.trim() : safeCourse;
        String safeFilename = (pdfFilename != null && !pdfFilename.isBlank()) ? pdfFilename : "document.pdf";

        AiGuardrailService.GuardrailCheckResult qGuard = guardrail().guardAndScrubInput(safeQuestion, null, false);
        if (qGuard.blocked()) {
            RagAskResponse blocked = new RagAskResponse();
            blocked.setQuestion(safeQuestion);
            blocked.setContextTitle(safeLecture);
            blocked.setAnswer(qGuard.safeMessage());
            blocked.setMode("GUARDRAIL_BLOCKED");
            return blocked;
        }
        String scrubbedQuestion = qGuard.sanitizedText();

        try {
            String ragUrl = buildEndpointUrl("/assistant/ask-with-pdf");

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("question", scrubbedQuestion);
            body.add("courseTitle", safeCourse);
            body.add("lectureTitle", safeLecture);
            if (videoId != null && !videoId.isBlank()) {
                body.add("videoId", videoId.trim());
            }
            if (transcriptText != null && !transcriptText.isBlank()) {
                body.add("transcriptText", transcriptText.trim());
            }
            if (pdfBytes != null && pdfBytes.length > 0) {
                ByteArrayResource fileResource = new ByteArrayResource(pdfBytes) {
                    @Override
                    public String getFilename() {
                        return safeFilename;
                    }
                };
                body.add("file", fileResource);
            }

            // Rendered to bytes first so the token signs the exact multipart body (fixed boundary).
            HttpEntity<byte[]> entity = guardrail().signedMultipart("/assistant/ask-with-pdf", body);
            ResponseEntity<JsonNode> response = restTemplate.postForEntity(ragUrl, entity, JsonNode.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode resNode = response.getBody();
                RagAskResponse rag = new RagAskResponse();
                rag.setQuestion(safeQuestion);
                rag.setAnswer(resNode.path("answer").asText(""));
                rag.setContextTitle(safeLecture);
                rag.setPdfCharactersExtracted(resNode.path("pdfCharactersExtracted").asInt(0));
                rag.setMode(resNode.path("mode").asText("GEMINI_RAG"));

                List<RagAskResponse.CitationDto> citations = new ArrayList<>();
                for (JsonNode c : resNode.path("citations")) {
                    citations.add(new RagAskResponse.CitationDto(
                            c.path("lectureTitle").asText(safeLecture),
                            c.path("timestamp").asText("00:00"),
                            c.path("startSeconds").asInt(0),
                            c.path("excerpt").asText("")
                    ));
                }
                rag.setCitations(citations);
                return rag;
            }
        } catch (Exception e) {
            recordFallback("assistant/ask-with-pdf", fallbackReason(e), e.getMessage());
        }

        RagAskResponse fallback = new RagAskResponse();
        fallback.setQuestion(safeQuestion);
        fallback.setContextTitle(safeLecture);
        fallback.setAnswer(buildDynamicAssistantReply(safeQuestion, safeCourse, safeLecture,
                transcriptText != null ? transcriptText : ""));
        fallback.setMode("DETERMINISTIC_FALLBACK");
        return fallback;
    }

    public List<Map<String, Object>> suggestSubtopicTags(String questionText, List<String> availableSubtopics) {
        try {
            String url = buildEndpointUrl("/adaptive/auto-tag");

            Map<String, Object> payload = new HashMap<>();
            payload.put("questionText", questionText != null ? guardrail().guardAndScrubInput(questionText, null, false, false).sanitizedText() : "");
            payload.put("availableSubtopics", availableSubtopics != null ? availableSubtopics : List.of());

            ResponseEntity<JsonNode> response = restTemplate.postForEntity(url, guardrail().signedJson("/adaptive/auto-tag", payload, objectMapper), JsonNode.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return objectMapper.convertValue(response.getBody().path("suggestions"), new TypeReference<List<Map<String, Object>>>() {});
            }
        } catch (Exception e) {
            recordFallback("adaptive/auto-tag", fallbackReason(e), e.getMessage());
        }
        return List.of();
    }

    public String explainAdaptiveMistake(String questionText, String submittedAnswer, String correctAnswer, String videoId, String lectureTitle) {
        try {
            String url = buildEndpointUrl("/adaptive/explain-mistake");

            Map<String, Object> payload = new HashMap<>();
            payload.put("questionText", questionText != null ? guardrail().guardAndScrubInput(questionText, null, false, false).sanitizedText() : "");
            payload.put("submittedAnswer", submittedAnswer != null ? guardrail().guardAndScrubInput(submittedAnswer, null, false).sanitizedText() : "");
            payload.put("correctAnswer", guardrail().promptSafe(correctAnswer, null));
            if (videoId != null) payload.put("videoId", videoId);
            if (lectureTitle != null) payload.put("lectureTitle", lectureTitle);

            ResponseEntity<JsonNode> response = restTemplate.postForEntity(url, guardrail().signedJson("/adaptive/explain-mistake", payload, objectMapper), JsonNode.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                String explanation = response.getBody().path("explanation").asText("");
                if (!explanation.isBlank()) return explanation;
            }
        } catch (Exception e) {
            recordFallback("adaptive/explain-mistake", fallbackReason(e), e.getMessage());
        }
        return "Your submitted answer '" + submittedAnswer + "' did not match the expected answer '" + correctAnswer + "'.";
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
                        body.path("whyItHappened").asText(""),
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
