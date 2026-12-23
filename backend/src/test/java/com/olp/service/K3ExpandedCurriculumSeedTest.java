package com.olp.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.entity.EvaluationStatus;
import com.olp.entity.Question;
import com.olp.entity.QuestionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class K3ExpandedCurriculumSeedTest {

    private static final Path V23_PATH = Path.of("src/main/resources/db/migration/V23__seed_k3_arithmetic.sql");
    private static final Path V24_PATH = Path.of("src/main/resources/db/migration/V24__seed_k3_reading_writing.sql");
    private static final Path V26_PATH = Path.of("src/main/resources/db/migration/V26__expand_k3_curriculum.sql");
    private static final Path DB_SEED_PATH = Path.of("../db/03-seed.sql");

    private static final Pattern ARITH_TUPLE = Pattern.compile(
            "\\('([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'((?:[^']|'')*)',\\s*(NULL|'[^']*'),\\s*'([^']+)',\\s*'((?:[^']|'')*)'\\)"
    );

    private static final Pattern LITERACY_TUPLE = Pattern.compile(
            "\\('([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'((?:[^']|'')*)',\\s*'([^']+)',\\s*'((?:[^']|'')*)'\\)"
    );

    private static final Pattern ARITH_EXPR = Pattern.compile("\\b(\\d+)\\s*([+\\-x/])\\s*(\\d+)\\b");
    private static final Pattern READ_PROMPT = Pattern.compile("^Read aloud: \"([a-z]+)\"$");
    private static final Pattern TRACE_CUE = Pattern.compile("^Trace ([a-z0-9]) and (spell|write): ([a-z0-9]+)$");

    private static final Set<String> EXPECTED_ARITH_SLUGS = Set.of(
            "counting-to-10",
            "number-comparison",
            "single-digit-addition",
            "single-digit-subtraction",
            "place-value-tens-ones",
            "two-digit-addition-regrouping",
            "two-digit-subtraction-regrouping",
            "subtraction-across-zero",
            "multiplication-equal-groups",
            "division-equal-sharing",
            "arithmetic-word-problems"
    );

    private static final Set<String> EXPECTED_READING_SLUGS = Set.of(
            "letter-sounds",
            "cvc-short-vowels",
            "silent-e-words",
            "digraphs-sh-th-ch",
            "vowel-teams",
            "reading-fluency"
    );

    private static final Set<String> EXPECTED_WRITING_SLUGS = Set.of(
            "letter-tracing-bd",
            "letter-tracing-pq",
            "cvc-spelling",
            "phonetic-spelling",
            "silent-e-spelling"
    );

    private record SeedItem(String course, String slug, String difficulty, String type,
                            String qtext, String optionsRaw, String answer, String explanation) {}

    @Test
    void v26UsesLfAndIsMirroredVerbatimInDbSeedWithIdempotentGuards() throws Exception {
        String v26 = Files.readString(V26_PATH);
        String dbSeed = Files.readString(DB_SEED_PATH);

        assertFalse(v26.contains("\r"), "V26 migration must use LF line endings only");
        assertFalse(dbSeed.contains("\r"), "db/03-seed.sql must use LF line endings only");
        assertTrue(dbSeed.contains(v26.trim()), "db/03-seed.sql must contain exact verbatim mirror of V26");

        // Safe lookups & idempotent guards; no hardcoded IDs or subtopic mutations
        assertTrue(v26.contains("'K-3 Arithmetic Foundations'"));
        assertTrue(v26.contains("'K-3 Reading Foundations'"));
        assertTrue(v26.contains("'K-3 Writing Foundations'"));
        assertTrue(v26.contains("WHERE course_id = v_arith_id AND question_text = v_item.qtext"));
        assertTrue(v26.contains("WHERE course_id = v_read_id AND question_text = v_item.qtext"));
        assertTrue(v26.contains("WHERE course_id = v_write_id AND question_text = v_item.qtext"));
        assertTrue(v26.contains("VALUES (v_q_id, v_sub_id, 1.000, 'MANUAL')"));
        assertTrue(v26.contains("ON CONFLICT (question_id, subtopic_id) DO NOTHING"));
        assertTrue(v26.contains("ON CONFLICT (question_id) DO NOTHING"));
        assertTrue(v26.contains("WHEN 'EASY' THEN -0.500"));
        assertTrue(v26.contains("WHEN 'HARD' THEN 0.500"));
        assertTrue(v26.contains("ELSE 0.000"));
        assertFalse(v26.toUpperCase().contains("INSERT INTO SUBTOPICS"), "V26 must not alter or insert subtopics");
        assertFalse(v26.toUpperCase().contains("UPDATE SUBTOPICS"), "V26 must not modify subtopic slugs or bands");
    }

    @Test
    void v26AddsAtLeast150DistinctItemsAcrossAll22SkillsWithoutOverlap() throws Exception {
        String v23 = Files.readString(V23_PATH);
        String v24 = Files.readString(V24_PATH);
        String v26 = Files.readString(V26_PATH);

        List<SeedItem> arithItems = parseArithSection(v26, "AS v26a(");
        List<SeedItem> readItems = parseLiteracySection(v26, "K-3 Reading Foundations", "AS v26r(");
        List<SeedItem> writeItems = parseLiteracySection(v26, "K-3 Writing Foundations", "AS v26w(");

        assertTrue(arithItems.size() >= 60, "Expected >= 60 new arithmetic items, got " + arithItems.size());
        assertTrue(readItems.size() >= 50, "Expected >= 50 new reading items, got " + readItems.size());
        assertTrue(writeItems.size() >= 40, "Expected >= 40 new writing items, got " + writeItems.size());

        List<SeedItem> allV26 = new ArrayList<>();
        allV26.addAll(arithItems);
        allV26.addAll(readItems);
        allV26.addAll(writeItems);
        assertTrue(allV26.size() >= 150, "Expected >= 150 new items in V26, got " + allV26.size());

        // Zero duplicates inside V26
        Set<String> v26Keys = new HashSet<>();
        for (SeedItem item : allV26) {
            String key = item.course() + "||" + item.qtext();
            assertTrue(v26Keys.add(key), "Duplicate (course, question_text) in V26: " + key);
            assertTrue(Set.of("EASY", "MEDIUM", "HARD").contains(item.difficulty()),
                    "Invalid difficulty: " + item.difficulty());
        }

        // Verify zero overlap with V23 and V24
        Set<String> existingKeys = new HashSet<>();
        for (SeedItem item : parseArithSection(v23, "AS t(")) {
            existingKeys.add(item.course() + "||" + item.qtext());
        }
        String v24ReadSection = v24.substring(0, v24.indexOf("-- Writing course"));
        String v24WriteSection = v24.substring(v24.indexOf("-- Writing course"));
        for (SeedItem item : parseLiteracySection(v24ReadSection, "K-3 Reading Foundations", "AS t(")) {
            existingKeys.add(item.course() + "||" + item.qtext());
        }
        for (SeedItem item : parseLiteracySection(v24WriteSection, "K-3 Writing Foundations", "AS t(")) {
            existingKeys.add(item.course() + "||" + item.qtext());
        }
        assertEquals(66, existingKeys.size(), "Expected 66 baseline items across V23 + V24");
        for (String key : v26Keys) {
            assertFalse(existingKeys.contains(key), "V26 duplicates existing V23/V24 item: " + key);
        }
        assertTrue(existingKeys.size() + v26Keys.size() >= 216,
                "Expected >= 216 total items across V23 + V24 + V26");

        // All 22 existing slugs covered, no unknown slugs introduced
        Set<String> arithSlugs = new HashSet<>();
        arithItems.forEach(i -> arithSlugs.add(i.slug()));
        assertEquals(EXPECTED_ARITH_SLUGS, arithSlugs, "Arithmetic slugs mismatch");

        Set<String> readSlugs = new HashSet<>();
        readItems.forEach(i -> readSlugs.add(i.slug()));
        assertEquals(EXPECTED_READING_SLUGS, readSlugs, "Reading slugs mismatch");

        Set<String> writeSlugs = new HashSet<>();
        writeItems.forEach(i -> writeSlugs.add(i.slug()));
        assertEquals(EXPECTED_WRITING_SLUGS, writeSlugs, "Writing slugs mismatch");
    }

    @Test
    void allArithmeticExpressionsAndOptionsEvaluateAccuratelyAndSelfGrade() throws Exception {
        String v26 = Files.readString(V26_PATH);
        ObjectMapper mapper = new ObjectMapper();
        AutoGradingService grader = new AutoGradingService();
        K3MisconceptionClassifier classifier = K3MisconceptionClassifier.shared();

        List<SeedItem> arithItems = parseArithSection(v26, "AS v26a(");
        int evaluatedExpressions = 0;

        for (int i = 0; i < arithItems.size(); i++) {
            SeedItem item = arithItems.get(i);
            assertTrue("NUMERICAL".equals(item.type()) || "MULTIPLE_CHOICE".equals(item.type()),
                    "Invalid arithmetic question type: " + item.type());

            Question q = new Question();
            q.setId(i + 1);
            q.setQuestionText(item.qtext());
            q.setQuestionType(QuestionType.valueOf(item.type()));
            q.setCorrectAnswer(item.answer());
            q.setDefaultMarks(BigDecimal.ONE);
            q.setNegativeMarks(BigDecimal.ZERO);
            q.setNumericalTolerance(BigDecimal.ZERO);

            if ("MULTIPLE_CHOICE".equals(item.type())) {
                assertNotEquals("NULL", item.optionsRaw(), "MULTIPLE_CHOICE must include options JSON: " + item.qtext());
                String json = item.optionsRaw().substring(1, item.optionsRaw().length() - 1);
                List<String> options = mapper.readValue(json, new TypeReference<>() {});
                assertTrue(options.size() >= 2, "Need >= 2 options for: " + item.qtext());
                assertTrue(options.contains(item.answer()), "Options missing correct_answer for: " + item.qtext());
                assertEquals(options.size(), new HashSet<>(options).size(), "Duplicate options in: " + item.qtext());
                q.setOptionsJson(json);
            } else {
                assertEquals("NULL", item.optionsRaw(), "NUMERICAL options_json must be NULL: " + item.qtext());
                Matcher exprMatcher = ARITH_EXPR.matcher(item.qtext());
                if (exprMatcher.find()) {
                    long a = Long.parseLong(exprMatcher.group(1));
                    String op = exprMatcher.group(2);
                    long b = Long.parseLong(exprMatcher.group(3));
                    long expected = switch (op) {
                        case "+" -> a + b;
                        case "-" -> a - b;
                        case "x" -> a * b;
                        case "/" -> {
                            assertEquals(0, a % b, "Division must be exact: " + item.qtext());
                            yield a / b;
                        }
                        default -> throw new AssertionError("Unexpected op: " + op);
                    };
                    assertEquals(String.valueOf(expected), item.answer(),
                            "Math mismatch for expression '" + item.qtext() + "'");
                    evaluatedExpressions++;
                }
                if (!"place-value-tens-ones".equals(item.slug())) {
                    var diag = classifier.classify(item.qtext(), item.answer(), item.answer(), item.slug());
                    if (diag != null) {
                        assertEquals("CORRECT", diag.status(),
                                "Classifier rejected correct answer for: " + item.qtext());
                    }
                }
            }

            assertEquals(EvaluationStatus.CORRECT, grader.evaluateQuestion(q, item.answer()).getStatus(),
                    "Self-grading failed for arithmetic item: " + item.qtext());
        }

        assertTrue(evaluatedExpressions >= 40, "Expected >= 40 parsed arithmetic expressions, got " + evaluatedExpressions);
    }

    @Test
    void allReadingAndWritingItemsMatchFormatAndCoverAlphabetAndDigits() throws Exception {
        String v26 = Files.readString(V26_PATH);
        AutoGradingService grader = new AutoGradingService();

        List<SeedItem> readItems = parseLiteracySection(v26, "K-3 Reading Foundations", "AS v26r(");
        for (int i = 0; i < readItems.size(); i++) {
            SeedItem item = readItems.get(i);
            Matcher m = READ_PROMPT.matcher(item.qtext());
            assertTrue(m.matches(), "Reading prompt must match 'Read aloud: \"<word>\"': " + item.qtext());
            assertEquals(m.group(1), item.answer(), "Reading correct_answer must match quoted word: " + item.qtext());
            assertTrue(item.answer().equals(item.answer().toLowerCase()), "Reading answer must be lowercase: " + item.answer());
            assertFalse(item.explanation().isBlank(), "Reading explanation must be non-blank");

            Question q = shortAnswerQuestion(i + 1, item);
            assertEquals(EvaluationStatus.CORRECT, grader.evaluateQuestion(q, item.answer()).getStatus(),
                    "Reading self-grading failed for: " + item.qtext());
        }

        List<SeedItem> writeItems = parseLiteracySection(v26, "K-3 Writing Foundations", "AS v26w(");
        Set<Character> coveredChars = new HashSet<>();
        for (int i = 0; i < writeItems.size(); i++) {
            SeedItem item = writeItems.get(i);
            Matcher m = TRACE_CUE.matcher(item.qtext());
            assertTrue(m.matches(), "Writing prompt must match 'Trace <ch> and spell/write: <target>': " + item.qtext());
            char ch = m.group(1).charAt(0);
            String target = m.group(3);
            assertEquals(target, item.answer(), "Writing correct_answer must match target: " + item.qtext());
            assertTrue(target.indexOf(ch) >= 0, "Writing target '" + target + "' must contain traced char '" + ch + "'");
            coveredChars.add(ch);
            assertFalse(item.explanation().isBlank(), "Writing explanation must be non-blank");

            Question q = shortAnswerQuestion(i + 1000, item);
            assertEquals(EvaluationStatus.CORRECT, grader.evaluateQuestion(q, item.answer()).getStatus(),
                    "Writing self-grading failed for: " + item.qtext());
        }

        for (char c = 'a'; c <= 'z'; c++) {
            assertTrue(coveredChars.contains(c), "Writing prompts missing lowercase letter cue: " + c);
        }
        for (char d = '0'; d <= '9'; d++) {
            assertTrue(coveredChars.contains(d), "Writing prompts missing digit cue: " + d);
        }
    }

    private static Question shortAnswerQuestion(int id, SeedItem item) {
        Question q = new Question();
        q.setId(id);
        q.setQuestionText(item.qtext());
        q.setQuestionType(QuestionType.SHORT_ANSWER);
        q.setCorrectAnswer(item.answer());
        q.setDefaultMarks(BigDecimal.ONE);
        q.setNegativeMarks(BigDecimal.ZERO);
        q.setNumericalTolerance(BigDecimal.ZERO);
        return q;
    }

    private static List<SeedItem> parseArithSection(String sql, String endMarker) {
        int end = sql.indexOf(endMarker);
        assertTrue(end > 0, "Missing arithmetic end marker: " + endMarker);
        int start = sql.lastIndexOf("SELECT * FROM (VALUES", end);
        assertTrue(start >= 0 && start < end, "Missing arithmetic VALUES start before: " + endMarker);
        String block = sql.substring(start, end);

        List<SeedItem> items = new ArrayList<>();
        Matcher m = ARITH_TUPLE.matcher(block);
        while (m.find()) {
            items.add(new SeedItem(
                    "K-3 Arithmetic Foundations",
                    m.group(1),
                    m.group(3),
                    m.group(4),
                    m.group(5).replace("''", "'"),
                    m.group(6),
                    m.group(7),
                    m.group(8).replace("''", "'")
            ));
        }
        return items;
    }

    private static List<SeedItem> parseLiteracySection(String sql, String course, String endMarker) {
        int end = sql.indexOf(endMarker);
        assertTrue(end > 0, "Missing literacy end marker: " + endMarker);
        int start = sql.lastIndexOf("SELECT * FROM (VALUES", end);
        assertTrue(start >= 0 && start < end, "Missing literacy VALUES start before: " + endMarker);
        String block = sql.substring(start, end);

        List<SeedItem> items = new ArrayList<>();
        Matcher m = LITERACY_TUPLE.matcher(block);
        while (m.find()) {
            items.add(new SeedItem(
                    course,
                    m.group(1),
                    m.group(3),
                    "SHORT_ANSWER",
                    m.group(4).replace("''", "'"),
                    "NULL",
                    m.group(5),
                    m.group(6).replace("''", "'")
            ));
        }
        return items;
    }
}
