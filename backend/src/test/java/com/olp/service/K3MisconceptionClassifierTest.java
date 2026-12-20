package com.olp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static com.olp.service.K3MisconceptionClassifier.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 3.5 Step 4 on the Java side. The fixtures file is the same one ai-service/test_k3_rules.py reads, so a
 * rule that changes in one runtime and not the other fails here or there.
 */
class K3MisconceptionClassifierTest {

    private static final Path REPO = Path.of("..").toAbsolutePath().normalize();
    private static final Path CANONICAL = Path.of("src/main/resources/" + RULES_RESOURCE);
    private static final Path MIRROR = REPO.resolve("ai-service/k3/k3-misconception-rules.v1.json");
    private static final Path FIXTURES = REPO.resolve("eval/datasets/k3-classifier-fixtures.jsonl");

    private final K3MisconceptionClassifier classifier = K3MisconceptionClassifier.shared();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void aiServiceMirrorIsByteIdenticalToTheCanonicalRuleTable() throws Exception {
        assertEquals(sha(Files.readAllBytes(CANONICAL)), sha(Files.readAllBytes(MIRROR)),
                "ai-service/k3 has drifted from backend/src/main/resources/k3: copy the canonical file over it");
        assertEquals(sha(Files.readAllBytes(CANONICAL)), classifier.sha256());
        assertEquals("k3-rules-v1", classifier.version());
    }

    @Test
    void childHintTemplatesNeverNameTheAnswer() throws Exception {
        JsonNode rules = mapper.readTree(Files.readAllBytes(CANONICAL)).path("rules");
        rules.fields().forEachRemaining(e -> {
            assertFalse(e.getValue().path("childHint").asText().contains("{correct}"), e.getKey());
            double c = e.getValue().path("confidence").asDouble();
            assertTrue(c > 0 && c <= 1, e.getKey());
        });
    }

    @TestFactory
    List<DynamicTest> everySharedFixtureMatchesAiService() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (String line : Files.readAllLines(FIXTURES)) {
            if (line.isBlank()) continue;
            JsonNode f = mapper.readTree(line);
            tests.add(DynamicTest.dynamicTest(f.path("id").asText(), () -> {
                Classification c = classifier.classify(f.path("question").asText(), f.path("submitted").asText(),
                        f.path("correct").asText(), "");
                String status = c == null ? "NONE" : c.status();
                assertEquals(f.path("status").asText(), status);
                assertEquals(f.path("tag").isNull() ? null : f.path("tag").asText(), c == null ? null : c.misconceptionTag());
                if (f.has("probeQuestion")) {
                    assertNotNull(c.probe());
                    assertEquals(f.path("probeQuestion").asText(), c.probe().questionText());
                    Map<String, String> expected = new LinkedHashMap<>();
                    f.path("probeCandidates").fields().forEachRemaining(e -> expected.put(e.getKey(), e.getValue().asText()));
                    Map<String, String> actual = new LinkedHashMap<>();
                    c.probe().candidates().forEach((tag, cand) -> actual.put(tag, cand.answer()));
                    assertEquals(expected, actual);
                }
            }));
        }
        assertTrue(tests.size() >= 40, "fixture file shrank");
        return tests;
    }

    @Test
    void columnSimulatorsMatchTheStandardAlgorithmAndEachBug() {
        assertEquals(25L, simulateSubtraction(42, 17, null));
        assertEquals(35L, simulateSubtraction(42, 17, SFL));
        assertEquals(35L, simulateSubtraction(42, 17, FORGOT_BORROW));
        assertEquals(85L, simulateSubtraction(102, 17, null));
        assertEquals(95L, simulateSubtraction(102, 17, BORROW_ZERO), "102 - 17 -> 95 was misdiagnosed before");
        assertEquals(995L, simulateSubtraction(1003, 8, null));
        assertEquals(1105L, simulateSubtraction(1003, 8, BORROW_ZERO));
        assertNull(simulateSubtraction(17, 42, null));
        assertEquals(43L, simulateAddition(28, 15, null));
        assertEquals(100L, simulateAddition(99, 1, null));
        assertEquals(33L, simulateAddition(28, 15, CARRY_DROPPED));
        assertEquals(313L, simulateAddition(28, 15, CARRY_CONCAT));
        assertTrue(bugOutputs(42, "-", 18).containsKey(SFL));
        assertFalse(bugOutputs(42, "-", 18).containsKey(BORROW_ZERO), "a bug that gives the right answer is not a bug");
    }

    @Test
    void theFortyTwoMinusSeventeenCollisionIsExactlyTheOnesDifferByFiveCaseAndAlwaysGetsAProbe() {
        for (long a = 20; a < 100; a++) {
            for (long b = 10; b < a; b++) {
                if (a % 10 >= b % 10) continue;
                boolean collide = Objects.equals(simulateSubtraction(a, b, SFL), simulateSubtraction(a, b, FORGOT_BORROW));
                assertEquals((b % 10) - (a % 10) == 5, collide, a + " - " + b);
                if (!collide) continue;
                Probe probe = classifier.disambiguatingProbe(a, "-", b, List.of(SFL, FORGOT_BORROW), Map.of());
                assertNotNull(probe, a + " - " + b);
                Set<String> answers = new HashSet<>();
                probe.candidates().values().forEach(cand -> answers.add(cand.answer()));
                assertEquals(2, answers.size());
                assertFalse(answers.contains(probe.correctAnswer()));
            }
        }
    }

    @Test
    void ambiguousDiagnosisCarriesCandidatesReadyToResolve() {
        Classification c = classifier.classify("What is 42 - 17?", "35", "25", "");
        assertEquals(AMBIGUOUS, c.misconceptionTag());
        assertEquals(0.55, c.confidence(), 1e-9);
        assertEquals("What is 43 - 17?", c.probe().questionText());
        assertEquals("26", c.probe().correctAnswer());
        Candidate sfl = c.probe().candidates().get(SFL);
        assertEquals("34", sfl.answer());
        assertTrue(sfl.parentReason().contains("42 - 17"), "reasons describe the original item, not the probe");
        assertEquals(0.95, sfl.confidence(), 1e-9);
    }

    @Test
    void expressionsAreAnchoredToTheQuestion() {
        assertEquals("5+3", show(parseExpression("Unit 2 - 1: What is 5 + 3?")));
        assertEquals("12x3", show(parseExpression("Page 4: 12 x 3 = ?")));
        assertEquals("9-4", show(parseExpression("Lesson 1 - 2 practice. Solve 9 - 4")));
        assertNull(parseExpression("Spell cake"));
    }

    @Test
    void templatesFillLikeAiService() {
        assertEquals("In 42 - 17: !", fill("In {left} - {right}: {missing}!", Map.of("left", 42L, "right", 17L)));
        assertEquals("$1 ok", fill("{x} ok", Map.of("x", "$1")), "replacement text is literal");
    }

    @Test
    void skillNameOverridesTheRuleMicroSkillAndFallbackUsesTheTable() {
        assertEquals("Take-away within 100", classifier.classify("What is 42 - 18?", "36", "24", "Take-away within 100").microSkill());
        Classification fb = classifier.fallback("zz", "Rhyming");
        assertEquals("CONCEPT_PRACTICE_NEEDED", fb.misconceptionTag());
        assertEquals(0.65, fb.confidence(), 1e-9);
        assertTrue(fb.parentReason().contains("Rhyming"));
    }

    private static String show(Object expr) {
        if (expr == null) return null;
        String s = expr.toString(); // Expr[a=5, op=+, b=3]
        return s.replaceAll(".*a=(\\d+), op=([^,]+), b=(\\d+).*", "$1$2$3");
    }

    private static String sha(byte[] raw) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(raw)) hex.append(String.format("%02x", x));
        return hex.toString();
    }
}
