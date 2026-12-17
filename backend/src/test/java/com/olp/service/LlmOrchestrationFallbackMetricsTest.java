package com.olp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 3.5 Step 0: a fallback away from the Python ai-service must be observable.
 * Before this change every fallback logged at DEBUG, which hid an ai-service that was never deployed.
 */
class LlmOrchestrationFallbackMetricsTest {

    private LlmOrchestrationService service;
    private RestTemplate restTemplate;
    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() {
        service = new LlmOrchestrationService(null, null, null, new ObjectMapper());
        service.setAiGuardrailService(new AiGuardrailService("unit-test-secret-0123456789"));
        registry = new SimpleMeterRegistry();
        service.setMeterRegistry(registry);
        restTemplate = mock(RestTemplate.class);
        ReflectionTestUtils.setField(service, "restTemplate", restTemplate);
        ReflectionTestUtils.setField(service, "aiServiceUrl", "http://ai-service.invalid:8000");
    }

    private double fallbackCount(String endpoint, String reason) {
        Counter c = registry.find(LlmOrchestrationService.FALLBACK_METRIC)
                .tag("endpoint", endpoint).tag("reason", reason).counter();
        return c == null ? 0.0 : c.count();
    }

    @Test
    void unreachableAiServiceIsCountedAndStillDiagnosesLocally() {
        when(restTemplate.postForEntity(anyString(), any(), eq(JsonNode.class)))
                .thenThrow(new ResourceAccessException("Connection refused"));

        LlmOrchestrationService.DiagnosticResult result = service.diagnoseAdaptiveMistake(
                "What is 28 + 15?", "33", "43", "2-Digit Addition", "6-7", List.of());

        assertEquals("JAVA_DETERMINISTIC", result.tier(), "child still gets a local diagnosis");
        assertEquals("ADDITION_FORGOT_CARRY", result.misconceptionTag());
        assertEquals(1.0, fallbackCount("adaptive/diagnose-mistake", "UNREACHABLE"));
    }

    @Test
    void aiServiceServerErrorIsCountedWithStatus() {
        when(restTemplate.postForEntity(anyString(), any(), eq(JsonNode.class)))
                .thenThrow(new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE));

        service.diagnoseAdaptiveMistake("What is 28 + 15?", "33", "43", "", "6-7", List.of());

        assertEquals(1.0, fallbackCount("adaptive/diagnose-mistake", "HTTP_503"));
    }

    @Test
    void guardrailRejectionFromAiServiceIsNotAFallback() {
        when(restTemplate.postForEntity(anyString(), any(), eq(JsonNode.class)))
                .thenThrow(new org.springframework.web.client.HttpClientErrorException(HttpStatus.UNPROCESSABLE_ENTITY));

        LlmOrchestrationService.DiagnosticResult result = service.diagnoseAdaptiveMistake(
                "What is 28 + 15?", "33", "43", "", "6-7", List.of());

        assertTrue(result.blocked(), "422 is a deliberate guardrail block, not an outage");
        assertNull(registry.find(LlmOrchestrationService.FALLBACK_METRIC).counter());
    }

    @Test
    void worksWithoutAMeterRegistry() {
        service.setMeterRegistry(null);
        when(restTemplate.postForEntity(anyString(), any(), eq(JsonNode.class)))
                .thenThrow(new ResourceAccessException("Connection refused"));

        assertDoesNotThrow(() -> service.diagnoseAdaptiveMistake(
                "What is 28 + 15?", "33", "43", "", "6-7", List.of()));
    }

    @Test
    void totalHttpBudgetFitsFiveSeconds() {
        assertTrue(LlmOrchestrationService.DEFAULT_CONNECT_TIMEOUT_MS
                + LlmOrchestrationService.DEFAULT_READ_TIMEOUT_MS <= 5000);
    }
}
