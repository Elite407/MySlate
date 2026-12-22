package com.olp.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Option B (#22): Aggregate pilot instrumentation for the 10-20 family cohort (ages 5-8).
 * Strictly zero-PII: returns cohort-level counts and ratios only, never child rows or text.
 */
@RestController
@RequestMapping("/api/admin/pilot")
public class PilotTelemetryController {

    private final JdbcTemplate jdbcTemplate;

    public PilotTelemetryController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('admin', 'sub_admin')")
    public Map<String, Object> summary() {
        long activeFamilies = queryLong(
                "SELECT COUNT(DISTINCT parent_id) FROM child_profiles WHERE active = TRUE");
        long activeChildren = queryLong(
                "SELECT COUNT(*) FROM child_profiles WHERE active = TRUE");
        long totalChildSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL");
        long completedChildSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL AND status = 'COMPLETED'");
        long pausedDistressSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL AND status = 'PAUSED'");
        long returning7dChildren = queryLong(
                "SELECT COUNT(DISTINCT child_profile_id) FROM adaptive_quiz_sessions "
                        + "WHERE child_profile_id IS NOT NULL AND created_at >= NOW() - INTERVAL '7 days'");
        long unackedSafetyEvents = queryLong(
                "SELECT COUNT(*) FROM child_safety_events WHERE acknowledged_at IS NULL");
        long totalAiTokens30d = queryLong(
                "SELECT COALESCE(SUM(prompt_tokens + completion_tokens), 0) FROM ai_token_usage "
                        + "WHERE created_at >= NOW() - INTERVAL '30 days'");

        double completionRate = totalChildSessions == 0
                ? 0.0
                : Math.round((completedChildSessions * 10000.0) / totalChildSessions) / 10000.0;
        double d7ActiveRatio = activeChildren == 0
                ? 0.0
                : Math.round((returning7dChildren * 10000.0) / activeChildren) / 10000.0;
        // Conservative Gemini Flash blended estimate: ~$0.30 per 1M tokens.
        double estCostUsd30d = Math.round((totalAiTokens30d * 0.0000003) * 10000.0) / 10000.0;
        double estCostPerActiveChild = activeChildren == 0
                ? 0.0
                : Math.round((estCostUsd30d / activeChildren) * 10000.0) / 10000.0;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("activeFamilies", activeFamilies);
        out.put("activeChildren", activeChildren);
        out.put("totalChildSessions", totalChildSessions);
        out.put("completedChildSessions", completedChildSessions);
        out.put("pausedDistressSessions", pausedDistressSessions);
        out.put("sessionCompletionRate", completionRate);
        out.put("returning7dChildren", returning7dChildren);
        out.put("d7ActiveRatio", d7ActiveRatio);
        out.put("unacknowledgedSafetyEvents", unackedSafetyEvents);
        out.put("totalAiTokens30d", totalAiTokens30d);
        out.put("estimatedAiCostUsd30d", estCostUsd30d);
        out.put("estimatedAiCostPerChildUsd", estCostPerActiveChild);
        return out;
    }

    private long queryLong(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value != null ? value : 0L;
    }
}
