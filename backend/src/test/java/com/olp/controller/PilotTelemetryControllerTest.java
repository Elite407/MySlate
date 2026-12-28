package com.olp.controller;

import com.olp.service.PilotMetricsService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PilotTelemetryControllerTest {

    @Test
    void returnsNullForInsufficientDenominatorsNeverFakeZero() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of(
                "eligible_count", 0L,
                "returned_count", 0L,
                "active_days", 0L,
                "completed_days", 0L,
                "total_delta", 0.0,
                "total_secs", 0L,
                "total_resp", 0L,
                "ok_resp", 0L));

        Map<String, Object> out = new PilotTelemetryController(new PilotMetricsService(jdbc)).summary();

        assertEquals(0L, out.get("activeChildren"));
        assertNull(out.get("sessionCompletionRate"));
        assertNull(out.get("weeklyActiveRatio"));
        assertNull(out.get("d7ReturnRate"));
        assertNull(out.get("d30ReturnRate"));
        assertNull(out.get("daily10MinCompletionRate"));
        assertNull(out.get("deltaThetaPerPracticeHour"));
        assertNull(out.get("parentDigestOpenRate"));
        assertNull(out.get("parentDigestComprehensionRate"));
        assertNull(out.get("childAiCostPerActiveChildUsd"));
        assertTrue(out.get("metricDefinitions") instanceof Map<?, ?> defs && defs.containsKey("d7ReturnRate"));
    }
}
