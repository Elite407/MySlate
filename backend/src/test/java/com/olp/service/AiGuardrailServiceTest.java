package com.olp.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiGuardrailServiceTest {

    @Test
    void testHmacServiceTokenGenerationAndHeader() throws Exception {
        String secret = "super-secret-k3-key";
        AiGuardrailService service = new AiGuardrailService(secret);

        String token = service.buildServiceToken("POST", "/adaptive/diagnose-mistake", 1700000000L);
        assertNotNull(token);
        assertTrue(token.startsWith("v1.1700000000."));

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal("1700000000.POST./adaptive/diagnose-mistake".getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        assertEquals("v1.1700000000." + hex, token);

        HttpHeaders headers = new HttpHeaders();
        service.applyServiceAuthHeader(headers, "POST", "/adaptive/diagnose-mistake");
        assertTrue(headers.containsKey(AiGuardrailService.AI_TOKEN_HEADER));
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
