package com.olp.controller;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PilotTelemetryControllerTest {

    @Test
    void computesAggregateZeroPiiCohortMetrics() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(contains("DISTINCT parent_id"), eq(Long.class))).thenReturn(12L);
        when(jdbc.queryForObject(contains("COUNT(*) FROM child_profiles"), eq(Long.class))).thenReturn(20L);
        when(jdbc.queryForObject(contains("WHERE child_profile_id IS NOT NULL"), eq(Long.class))).thenReturn(100L);
        when(jdbc.queryForObject(contains("status = 'COMPLETED'"), eq(Long.class))).thenReturn(75L);
        when(jdbc.queryForObject(contains("status = 'PAUSED'"), eq(Long.class))).thenReturn(2L);
        when(jdbc.queryForObject(contains("INTERVAL '7 days'"), eq(Long.class))).thenReturn(15L);
        when(jdbc.queryForObject(contains("acknowledged_at IS NULL"), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject(contains("ai_token_usage"), eq(Long.class))).thenReturn(1_000_000L);

        PilotTelemetryController controller = new PilotTelemetryController(jdbc);
        Map<String, Object> out = controller.summary();

        assertEquals(12L, out.get("activeFamilies"));
        assertEquals(20L, out.get("activeChildren"));
        assertEquals(0.75, out.get("sessionCompletionRate"));
        assertEquals(0.75, out.get("d7ActiveRatio"));
        assertEquals(0.3, out.get("estimatedAiCostUsd30d"));
        assertEquals(0.015, out.get("estimatedAiCostPerChildUsd"));
    }
}
