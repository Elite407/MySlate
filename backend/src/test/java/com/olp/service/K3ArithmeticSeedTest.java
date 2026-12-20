package com.olp.service;

import com.olp.entity.EvaluationStatus;
import com.olp.entity.Question;
import com.olp.entity.QuestionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class K3ArithmeticSeedTest {

    private static final Path V23_PATH = Path.of("src/main/resources/db/migration/V23__seed_k3_arithmetic.sql");
    private static final Path DB_SEED_PATH = Path.of("../db/03-seed.sql");

    @Test
    void testV23AndDbSeedMirrorMatchAndIncludeAllBandsAndPrerequisites() throws Exception {
        String v23 = Files.readString(V23_PATH);
        String dbSeed = Files.readString(DB_SEED_PATH);

        assertFalse(v23.contains("\r\n"), "V23 migration must use LF line endings");
        assertTrue(v23.contains("'K-3 Arithmetic Foundations'"));

        // Verify all 3 developmental bands exist so MasteryService.isK3Curriculum returns true
        assertTrue(v23.contains("'4-5'"));
        assertTrue(v23.contains("'6-7'"));
        assertTrue(v23.contains("'8-9'"));

        // Verify all 11 subtopic slugs are mirrored identically in db/03-seed.sql
        List<String> expectedSlugs = List.of(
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
        for (String slug : expectedSlugs) {
            assertTrue(v23.contains("'" + slug + "'"), "Missing slug in V23: " + slug);
            assertTrue(dbSeed.contains("'" + slug + "'"), "Missing slug in db/03-seed.sql: " + slug);
        }

        // Verify question tuples block in V23 matches db/03-seed.sql byte-for-byte
        int v23ValuesStart = v23.indexOf("SELECT * FROM (VALUES");
        int v23ValuesEnd = v23.indexOf(") AS t(slug,");
        assertTrue(v23ValuesStart > 0 && v23ValuesEnd > v23ValuesStart);
        String v23Questions = v23.substring(v23ValuesStart, v23ValuesEnd)
                .replaceAll("(?m)^\\s*--.*\\n", "")
                .replaceAll("\\n{2,}", "\n");

        int seedValuesStart = dbSeed.indexOf("SELECT * FROM (VALUES");
        int seedValuesEnd = dbSeed.indexOf(") AS t(slug,");
        assertTrue(seedValuesStart > 0 && seedValuesEnd > seedValuesStart);
        String seedQuestions = dbSeed.substring(seedValuesStart, seedValuesEnd)
                .replaceAll("\\n{2,}", "\n");

        assertEquals(v23Questions.trim(), seedQuestions.trim(), "Seeded K-3 questions drifted between V23 and db/03-seed.sql");
    }

    @Test
    void testEverySeededQuestionGradesCorrectlyAndTriggersExpectedClassifierTags() throws Exception {
        String v23 = Files.readString(V23_PATH);
        AutoGradingService grader = new AutoGradingService();
        K3MisconceptionClassifier classifier = K3MisconceptionClassifier.shared();

        Pattern tuplePattern = Pattern.compile(
                "\\('([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'((?:[^']|'')*)',\\s*(NULL|'[^']*'),\\s*'([^']+)',\\s*'((?:[^']|'')*)'\\)"
        );
        Matcher m = tuplePattern.matcher(v23);
        int count = 0;
        while (m.find()) {
            count++;
            String slug = m.group(1);
            String type = m.group(4);
            String qtext = m.group(5).replace("''", "'");
            String optionsRaw = m.group(6);
            String answer = m.group(7);

            Question q = new Question();
            q.setId(count);
            q.setQuestionText(qtext);
            q.setQuestionType(QuestionType.valueOf(type));
            if (!"NULL".equals(optionsRaw)) {
                q.setOptionsJson(optionsRaw.substring(1, optionsRaw.length() - 1));
            }
            q.setCorrectAnswer(answer);
            q.setDefaultMarks(BigDecimal.ONE);
            q.setNegativeMarks(BigDecimal.ZERO);
            q.setNumericalTolerance(BigDecimal.ZERO);

            var eval = grader.evaluateQuestion(q, answer);
            assertEquals(EvaluationStatus.CORRECT, eval.getStatus(),
                    "Seeded question failed self-grading for " + slug + ": " + qtext);

            if ("NUMERICAL".equals(type)) {
                var diag = classifier.classify(qtext, answer, answer, slug);
                if (!"place-value-tens-ones".equals(slug)) {
                    assertNotNull(diag, "Expected deterministic correctness guard for: " + qtext);
                }
                if (diag != null) {
                    assertEquals("CORRECT", diag.status(), "Classifier misclassified correct answer for: " + qtext);
                }
            }
        }
        assertEquals(44, count, "Expected 44 seeded K-3 Arithmetic questions (4 per atomic skill)");

        // Spot-check classic misconceptions on the seeded canonical items
        assertEquals("AMBIGUOUS_REGROUPING",
                classifier.classify("What is 42 - 17?", "35", "25", "two-digit-subtraction-regrouping").misconceptionTag());
        assertEquals("SUBTRACTION_BORROW_ACROSS_ZERO",
                classifier.classify("What is 102 - 17?", "95", "85", "subtraction-across-zero").misconceptionTag());
        assertEquals("ADDITION_FORGOT_CARRY",
                classifier.classify("What is 28 + 15?", "33", "43", "two-digit-addition-regrouping").misconceptionTag());
        assertEquals("MULTIPLICATION_ADDED_INSTEAD",
                classifier.classify("What is 3 x 4?", "7", "12", "multiplication-equal-groups").misconceptionTag());
        assertEquals("DIVISION_MULTIPLIED_INSTEAD",
                classifier.classify("What is 12 / 3?", "36", "4", "division-equal-sharing").misconceptionTag());
        assertEquals("WORD_PROBLEM_WRONG_OPERATION",
                classifier.classify("Sam had 14 stickers and gave away 6. How many stickers are left?", "20", "8", "arithmetic-word-problems").misconceptionTag());
    }
}
