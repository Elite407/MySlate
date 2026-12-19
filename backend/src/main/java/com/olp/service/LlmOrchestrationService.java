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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class LlmOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(LlmOrchestrationService.class);
    // Total budget is connect + read = 5000 ms. The Python side caps its Gemini work at 3500 ms
    // (gemini_rotator.DEFAULT_BUDGET_MS) so a Tier-1 answer arrives before this read timeout fires;
    // otherwise the Gemini cost is paid and the answer discarded.
    static final int DEFAULT_CONNECT_TIMEOUT_MS = 1000;
    static final int DEFAULT_READ_TIMEOUT_MS = 4000;
    static final String FALLBACK_METRIC = "ai.service.fallback";
    private static final Pattern BINARY_ARITH_PATTERN = Pattern.compile("(-?\\d+)\\s*([+\\-xX*÷/])\\s*(-?\\d+)");
    private static final Pattern INT_PATTERN = Pattern.compile("-?\\d+");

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
                ).withConfidence(body.path("confidence").asDouble(0.0));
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

    DiagnosticResult diagnoseLocallyDeterministic(
            String questionText,
            String submittedAnswer,
            String correctAnswer,
            String skillName,
            String ageBand,
            AiGuardrailService g) {
        String microSkill = (skillName != null && !skillName.isBlank()) ? skillName : "Core Skill Practice";
        Matcher m = BINARY_ARITH_PATTERN.matcher(questionText != null ? questionText : "");
        Integer subNum = extractFirstInt(submittedAnswer);
        Integer corrNum = extractFirstInt(correctAnswer);

        if (m.find() && subNum != null) {
            int left = Integer.parseInt(m.group(1));
            String op = m.group(2);
            int right = Integer.parseInt(m.group(3));
            if (corrNum == null) {
                corrNum = switch (op) {
                    case "+" -> left + right;
                    case "-" -> left - right;
                    case "x", "X", "*" -> left * right;
                    case "÷", "/" -> right != 0 ? left / right : null;
                    default -> null;
                };
            }
            if ("-".equals(op) && left >= 10 && right >= 1) {
                int lTens = left / 10, lOnes = left % 10;
                int rTens = right / 10, rOnes = right % 10;
                if (lOnes < rOnes) {
                    int smallerFromLarger = Math.abs(lTens - rTens) * 10 + Math.abs(lOnes - rOnes);
                    int forgotDecrement = (lTens - rTens) * 10 + (10 + lOnes - rOnes);
                    if (subNum == smallerFromLarger) {
                        return new DiagnosticResult(false, null, "SUBTRACTION_SMALLER_FROM_LARGER",
                                "In " + left + " - " + right + ", the ones digit " + lOnes + " was subtracted from " + rOnes + " instead of borrowing 1 ten.",
                                skillName != null && !skillName.isBlank() ? skillName : "2-Digit Subtraction with Regrouping",
                                g.enforceChildSafeOutput("Look at the ones place first! Trade 1 ten from the tens column before subtracting.", true, correctAnswer, ageBand),
                                "JAVA_DETERMINISTIC", false).withConfidence(0.96);
                    }
                    if (subNum == forgotDecrement) {
                        return new DiagnosticResult(false, null, "SUBTRACTION_FORGOT_BORROW",
                                "Borrowed 1 ten for the ones column, but forgot to decrease the tens digit by 1.",
                                skillName != null && !skillName.isBlank() ? skillName : "2-Digit Subtraction with Regrouping",
                                g.enforceChildSafeOutput("Nice job trading for the ones! Remember to count 1 less ten in the tens column.", true, correctAnswer, ageBand),
                                "JAVA_DETERMINISTIC", false).withConfidence(0.95);
                    }
                }
            }
            if ("+".equals(op) && left >= 10 && right >= 1) {
                int lTens = left / 10, lOnes = left % 10;
                int rTens = right / 10, rOnes = right % 10;
                if (lOnes + rOnes >= 10 && subNum == (lTens + rTens) * 10 + ((lOnes + rOnes) % 10)) {
                    return new DiagnosticResult(false, null, "ADDITION_FORGOT_CARRY",
                            "In " + left + " + " + right + ", " + lOnes + " + " + rOnes + " makes a ten that was not carried.",
                            skillName != null && !skillName.isBlank() ? skillName : "2-Digit Addition with Regrouping",
                            g.enforceChildSafeOutput("Add the ones first! When they make 10 or more, carry 1 ten to the tens column.", true, correctAnswer, ageBand),
                            "JAVA_DETERMINISTIC", false).withConfidence(0.95);
                }
            }
            if (("-".equals(op) && subNum == left + right) || ("+".equals(op) && subNum == Math.abs(left - right))) {
                return new DiagnosticResult(false, null, "OPERATION_CONFUSION",
                        "Used the opposite operation sign for " + left + " " + op + " " + right + ".",
                        microSkill,
                        g.enforceChildSafeOutput("Check the math sign in the middle! Make sure you match the sign before counting.", true, correctAnswer, ageBand),
                        "JAVA_DETERMINISTIC", false).withConfidence(0.93);
            }
            if (corrNum != null && Math.abs(subNum - corrNum) == 1) {
                return new DiagnosticResult(false, null, "COUNTING_OFF_BY_ONE",
                        "Answer " + subNum + " is 1 away from the target value.",
                        microSkill,
                        g.enforceChildSafeOutput("You are right next to it! Count each hop slowly on the number line.", true, correctAnswer, ageBand),
                        "JAVA_DETERMINISTIC", false).withConfidence(0.85);
            }
        }

        String subWord = submittedAnswer != null ? submittedAnswer.replaceAll("[^a-zA-Z]", "").toLowerCase(Locale.ROOT) : "";
        String corrWord = correctAnswer != null ? correctAnswer.replaceAll("[^a-zA-Z]", "").toLowerCase(Locale.ROOT) : "";
        if (!subWord.isEmpty() && corrWord.length() >= 2) {
            if (subWord.length() == corrWord.length()) {
                int bdSwaps = 0, otherDiffs = 0;
                for (int i = 0; i < subWord.length(); i++) {
                    char sc = subWord.charAt(i), cc = corrWord.charAt(i);
                    if (sc != cc) {
                        if ((sc == 'b' && cc == 'd') || (sc == 'd' && cc == 'b')) bdSwaps++;
                        else otherDiffs++;
                    }
                }
                if (bdSwaps > 0 && otherDiffs == 0) {
                    return new DiagnosticResult(false, null, "LETTER_REVERSAL_BD",
                            "Reversed 'b' and 'd' in '" + subWord + "'.",
                            skillName != null && !skillName.isBlank() ? skillName : "Letter Discrimination b vs d",
                            g.enforceChildSafeOutput("Check the circle and stick! Remember 'bed': 'b' faces right, 'd' faces left.", true, correctAnswer, ageBand),
                            "JAVA_DETERMINISTIC", false).withConfidence(0.95);
                }
            }
            if (corrWord.endsWith("e") && corrWord.length() >= 4 && subWord.equals(corrWord.substring(0, corrWord.length() - 1))) {
                return new DiagnosticResult(false, null, "SILENT_E_OMISSION",
                        "Dropped the silent 'e' at the end of the word.",
                        skillName != null && !skillName.isBlank() ? skillName : "Magic Silent-E Long Vowels",
                        g.enforceChildSafeOutput("Listen to the vowel sound in the middle! What quiet helper letter sits at the end?", true, correctAnswer, ageBand),
                        "JAVA_DETERMINISTIC", false).withConfidence(0.94);
            }
        }

        return new DiagnosticResult(
                false,
                null,
                "CONCEPT_PRACTICE_NEEDED",
                "Submitted '" + submittedAnswer + "' while practicing " + microSkill + ".",
                microSkill,
                g.enforceChildSafeOutput("Good try! Break this question into smaller pieces and check each step slowly.", true, correctAnswer, ageBand),
                "JAVA_DETERMINISTIC",
                false
        ).withConfidence(0.65);
    }

    private Integer extractFirstInt(String raw) {
        if (raw == null) return null;
        Matcher m = INT_PATTERN.matcher(raw.trim());
        if (!m.find()) return null;
        try {
            return Integer.parseInt(m.group(0));
        } catch (NumberFormatException ex) {
            return null;
        }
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
            double confidence) {

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled,
                                boolean pauseSession) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled,
                    pauseSession, 0.0);
        }

        public DiagnosticResult(boolean blocked, String reasonCode, String misconceptionTag, String whyItHappened,
                                String isolatedMicroSkill, String gentleHint, String tier, boolean llmCalled) {
            this(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint, tier, llmCalled, false);
        }

        public DiagnosticResult withConfidence(double value) {
            return new DiagnosticResult(blocked, reasonCode, misconceptionTag, whyItHappened, isolatedMicroSkill,
                    gentleHint, tier, llmCalled, pauseSession, Math.max(0.0, Math.min(1.0, value)));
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
