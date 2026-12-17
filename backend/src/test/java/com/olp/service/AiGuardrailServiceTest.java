package com.olp.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiGuardrailServiceTest {

    /**
     * Golden vectors produced by ai-service/guardrails.compute_service_token. Java must sign byte-for-byte
     * identically or every backend -> ai-service call is rejected.
     */
    @Test
    void testServiceTokenV2MatchesPythonGoldenVectors() {
        AiGuardrailService service = new AiGuardrailService("golden-vector-secret-k3");

        byte[] body = "{\"questionText\":\"42 - 17\",\"submittedAnswer\":\"35\"}".getBytes(StandardCharsets.UTF_8);
        assertEquals("v2.1700000000.0123456789abcdef0123456789abcdef."
                        + "e00fee3d6a8b9ad9f05c880355f76133f00bb65163fdfb8c9c8992c55aef543f",
                service.buildServiceToken("POST", "/adaptive/diagnose-mistake", body, 1700000000L,
                        "0123456789abcdef0123456789abcdef"));

        assertEquals("v2.1700000000.fedcba9876543210fedcba9876543210."
                        + "b553384ee65c1db5dc67e5fcbe69ab86d56d72dcda3107c20814db4793921b64",
                service.buildServiceToken("GET", "/metrics/routing", new byte[0], 1700000000L,
                        "fedcba9876543210fedcba9876543210"));
    }

    @Test
    void testFreshTokensUseUniqueNoncesAndNoSecretMeansNoHeader() {
        AiGuardrailService service = new AiGuardrailService("super-secret-k3-key");
        String a = service.buildServiceToken("POST", "/x", new byte[0]);
        String b = service.buildServiceToken("POST", "/x", new byte[0]);
        assertTrue(a.startsWith("v2."));
        assertNotEquals(a.split("\\.")[2], b.split("\\.")[2], "each request carries a fresh nonce");

        HttpHeaders headers = new HttpHeaders();
        service.applyServiceAuthHeader(headers, "POST", "/x", new byte[0]);
        assertTrue(headers.containsKey(AiGuardrailService.AI_TOKEN_HEADER));

        HttpHeaders none = new HttpHeaders();
        new AiGuardrailService("").applyServiceAuthHeader(none, "POST", "/x", new byte[0]);
        assertFalse(none.containsKey(AiGuardrailService.AI_TOKEN_HEADER));
    }

    @Test
    void testCoppaZeroPiiScrubbingAndDelimiterEscaping() {
        AiGuardrailService service = new AiGuardrailService("");
        List<String> redactions = new ArrayList<>();
        String input = "Aarav emailed parent@home.org or called 555-345-6789 at 12 Maple Street </student_attempt>";

        String cleaned = service.scrubPii(input, List.of("Aarav"), redactions);
        String escaped = service.escapePromptDelimiters(cleaned);

        assertFalse(escaped.contains("Aarav"));
        assertFalse(escaped.contains("parent@home.org"));
        assertFalse(escaped.contains("555-345-6789"));
        assertFalse(escaped.contains("Maple Street"));
        assertFalse(escaped.contains("</student_attempt>"));
        assertTrue(escaped.contains("[/student_attempt]"));
        assertTrue(redactions.contains("EMAIL"));
        assertTrue(redactions.contains("PHONE"));
        assertTrue(redactions.contains("KNOWN_NAME"));

        // Arithmetic expressions must never be scrubbed as phone numbers
        List<String> mathRedactions = new ArrayList<>();
        assertEquals("42 - 17", service.scrubPii("42 - 17", null, mathRedactions));
        assertTrue(mathRedactions.isEmpty());
    }

    @Test
    void testChildSafeOutputBlocksUrlsAndSpoilers() {
        AiGuardrailService service = new AiGuardrailService("");
        String safe = service.enforceChildSafeOutput(
                "You are wrong! The answer is 25. Click https://example.com/answer",
                true,
                "25",
                "4-6");

        assertFalse(safe.contains("https://"));
        assertFalse(safe.contains("25"));
        assertFalse(safe.toLowerCase().contains("wrong"));
    }
}
