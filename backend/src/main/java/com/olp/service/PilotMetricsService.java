package com.olp.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Option B (#22, #40): Aggregate zero-PII pilot instrumentation for the 10-20 family cohort.
 *
 * <p>Returns cohort-level counts, ratios, and explicit definitions only — never child rows or text.
 * Metrics whose denominator lacks sufficient data return {@code null} ("not enough data"), never {@code 0}.</p>
 */
@Service
public class PilotMetricsService {

    private static final double GEMINI_FLASH_EST_USD_PER_TOKEN = 0.0000003;

    private final JdbcTemplate jdbcTemplate;

    public PilotMetricsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> summary() {
        long activeFamilies = queryLong(
                "SELECT COUNT(DISTINCT parent_id) FROM child_profiles WHERE is_active = TRUE");
        long activeChildren = queryLong(
                "SELECT COUNT(*) FROM child_profiles WHERE is_active = TRUE");
        long totalChildSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL");
        long completedChildSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL AND status = 'COMPLETED'");
        long pausedDistressSessions = queryLong(
                "SELECT COUNT(*) FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL AND status = 'PAUSED'");
        long unackedSafetyEvents = queryLong(
                "SELECT COUNT(*) FROM child_safety_events WHERE acknowledged_at IS NULL");

        long readingAttempts30d = queryLong(
                "SELECT COUNT(*) FROM mastery_snapshots WHERE source = 'K-3 READING' AND created_at >= NOW() - INTERVAL '30 days'");
        long writingAttempts30d = queryLong(
                "SELECT COUNT(*) FROM mastery_snapshots WHERE source = 'K-3 WRITING' AND created_at >= NOW() - INTERVAL '30 days'");
        long arithmeticAttempts30d = queryLong(
                "SELECT COUNT(*) FROM mastery_snapshots WHERE source = 'K-3 ARITHMETIC' AND created_at >= NOW() - INTERVAL '30 days'");

        long weeklyActiveChildren = queryLong(
                "SELECT COUNT(DISTINCT child_profile_id) FROM ("
                        + "SELECT child_profile_id FROM adaptive_quiz_sessions "
                        + "WHERE child_profile_id IS NOT NULL AND created_at >= NOW() - INTERVAL '7 days' "
                        + "UNION "
                        + "SELECT child_profile_id FROM mastery_snapshots "
                        + "WHERE created_at >= NOW() - INTERVAL '7 days'"
                        + ") act");

        // Cohort retention relative to each child's first recorded activity.
        Map<String, Object> d7 = queryRow(
                "WITH activity AS ("
                        + "SELECT child_profile_id, created_at AS ts FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL "
                        + "UNION ALL "
                        + "SELECT child_profile_id, created_at AS ts FROM mastery_snapshots"
                        + "), first_act AS ("
                        + "SELECT child_profile_id, MIN(ts) AS first_at FROM activity GROUP BY child_profile_id"
                        + "), eligible AS ("
                        + "SELECT child_profile_id, first_at FROM first_act WHERE first_at <= NOW() - INTERVAL '7 days'"
                        + ") "
                        + "SELECT COUNT(*) AS eligible_count, "
                        + "COUNT(DISTINCT CASE WHEN EXISTS ("
                        + "  SELECT 1 FROM activity a WHERE a.child_profile_id = e.child_profile_id "
                        + "  AND a.ts >= e.first_at + INTERVAL '7 days'"
                        + ") THEN e.child_profile_id END) AS returned_count "
                        + "FROM eligible e");
        long d7Eligible = toLong(d7.get("eligible_count"));
        long d7Returned = toLong(d7.get("returned_count"));

        Map<String, Object> d30 = queryRow(
                "WITH activity AS ("
                        + "SELECT child_profile_id, created_at AS ts FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL "
                        + "UNION ALL "
                        + "SELECT child_profile_id, created_at AS ts FROM mastery_snapshots"
                        + "), first_act AS ("
                        + "SELECT child_profile_id, MIN(ts) AS first_at FROM activity GROUP BY child_profile_id"
                        + "), eligible AS ("
                        + "SELECT child_profile_id, first_at FROM first_act WHERE first_at <= NOW() - INTERVAL '30 days'"
                        + ") "
                        + "SELECT COUNT(*) AS eligible_count, "
                        + "COUNT(DISTINCT CASE WHEN EXISTS ("
                        + "  SELECT 1 FROM activity a WHERE a.child_profile_id = e.child_profile_id "
                        + "  AND a.ts >= e.first_at + INTERVAL '30 days'"
                        + ") THEN e.child_profile_id END) AS returned_count "
                        + "FROM eligible e");
        long d30Eligible = toLong(d30.get("eligible_count"));
        long d30Returned = toLong(d30.get("returned_count"));

        // 10-minute daily completion across adaptive questions + reading/writing snapshots.
        Map<String, Object> daily = queryRow(
                "WITH events AS ("
                        + "SELECT s.child_profile_id, DATE(q.answered_at) AS day, "
                        + "COALESCE(LEAST(GREATEST(q.response_seconds, 0), 3600), "
                        + "  LEAST(GREATEST(EXTRACT(EPOCH FROM (q.answered_at - q.served_at))::bigint, 0), 3600)) AS secs "
                        + "FROM adaptive_served_questions q "
                        + "JOIN adaptive_quiz_sessions s ON s.id = q.session_id "
                        + "WHERE s.child_profile_id IS NOT NULL AND q.answered_at IS NOT NULL "
                        + "UNION ALL "
                        + "SELECT m.child_profile_id, DATE(m.created_at) AS day, "
                        + "LEAST(GREATEST(m.response_seconds, 0), 3600)::bigint AS secs "
                        + "FROM mastery_snapshots m "
                        + "WHERE m.source IN ('K-3 READING', 'K-3 WRITING') "
                        + "AND m.response_seconds IS NOT NULL AND m.response_seconds > 0"
                        + "), per_day AS ("
                        + "SELECT child_profile_id, day, SUM(secs) AS total_secs "
                        + "FROM events GROUP BY child_profile_id, day"
                        + ") "
                        + "SELECT COUNT(*) AS active_days, "
                        + "COUNT(*) FILTER (WHERE total_secs >= 600) AS completed_days "
                        + "FROM per_day");
        long activeChildDays = toLong(daily.get("active_days"));
        long daily10MinCompletedDays = toLong(daily.get("completed_days"));

        // Delta theta per active practice hour (only timed mastery updates).
        Map<String, Object> gain = queryRow(
                "SELECT COALESCE(SUM(delta_theta), 0) AS total_delta, "
                        + "COALESCE(SUM(LEAST(GREATEST(response_seconds, 0), 3600)), 0) AS total_secs "
                        + "FROM mastery_snapshots "
                        + "WHERE response_seconds IS NOT NULL AND response_seconds > 0");
        double totalDeltaTheta = round4(toDouble(gain.get("total_delta")));
        long measuredSecs = toLong(gain.get("total_secs"));
        Double measuredHours = measuredSecs == 0 ? null : round4(measuredSecs / 3600.0);
        Double deltaThetaPerPracticeHour = measuredSecs == 0 ? null : round4(totalDeltaTheta / (measuredSecs / 3600.0));

        // Parent digest open & comprehension rates.
        long digestEligible = queryLong(
                "SELECT COUNT(DISTINCT child_profile_id) FROM ("
                        + "SELECT child_profile_id FROM adaptive_quiz_sessions WHERE child_profile_id IS NOT NULL "
                        + "UNION "
                        + "SELECT child_profile_id FROM mastery_snapshots"
                        + ") active_learners");
        long digestOpened = queryLong(
                "SELECT COUNT(DISTINCT child_profile_id) FROM parent_digest_events WHERE event_type = 'OPENED'");
        Map<String, Object> comp = queryRow(
                "SELECT COUNT(*) AS total_resp, "
                        + "COUNT(*) FILTER (WHERE understood = TRUE) AS ok_resp "
                        + "FROM parent_digest_events "
                        + "WHERE event_type = 'COMPREHENSION_CHECK' AND understood IS NOT NULL");
        long compTotal = toLong(comp.get("total_resp"));
        long compOk = toLong(comp.get("ok_resp"));

        // Child AI usage.
        long childAiTokens30d = queryLong(
                "SELECT COALESCE(SUM(prompt_tokens + completion_tokens), 0) FROM ai_token_usage "
                        + "WHERE child_profile_id IS NOT NULL AND created_at >= NOW() - INTERVAL '30 days'");

        double childAiCostUsd30d = round4(childAiTokens30d * GEMINI_FLASH_EST_USD_PER_TOKEN);
        Double childAiCostPerActiveChildUsd = activeChildren == 0
                ? null
                : round4(childAiCostUsd30d / activeChildren);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("activeFamilies", activeFamilies);
        out.put("activeChildren", activeChildren);
        out.put("totalChildSessions", totalChildSessions);
        out.put("completedChildSessions", completedChildSessions);
        out.put("pausedDistressSessions", pausedDistressSessions);
        out.put("sessionCompletionRate", ratioOrNull(completedChildSessions, totalChildSessions));
        out.put("weeklyActiveChildren", weeklyActiveChildren);
        out.put("weeklyActiveRatio", ratioOrNull(weeklyActiveChildren, activeChildren));
        out.put("d7EligibleChildren", d7Eligible);
        out.put("d7ReturnedChildren", d7Returned);
        out.put("d7ReturnRate", ratioOrNull(d7Returned, d7Eligible));
        out.put("d30EligibleChildren", d30Eligible);
        out.put("d30ReturnedChildren", d30Returned);
        out.put("d30ReturnRate", ratioOrNull(d30Returned, d30Eligible));
        out.put("activeChildDays", activeChildDays);
        out.put("daily10MinCompletedDays", daily10MinCompletedDays);
        out.put("daily10MinCompletionRate", ratioOrNull(daily10MinCompletedDays, activeChildDays));
        out.put("measuredPracticeHours", measuredHours);
        out.put("totalDeltaTheta", measuredSecs == 0 ? null : totalDeltaTheta);
        out.put("deltaThetaPerPracticeHour", deltaThetaPerPracticeHour);
        out.put("readingAttempts30d", readingAttempts30d);
        out.put("writingAttempts30d", writingAttempts30d);
        out.put("arithmeticAttempts30d", arithmeticAttempts30d);
        out.put("parentDigestEligibleChildren", digestEligible);
        out.put("parentDigestOpenedChildren", digestOpened);
        out.put("parentDigestOpenRate", ratioOrNull(digestOpened, digestEligible));
        out.put("parentDigestComprehensionResponses", compTotal);
        out.put("parentDigestComprehensionRate", ratioOrNull(compOk, compTotal));
        out.put("unacknowledgedSafetyEvents", unackedSafetyEvents);
        out.put("childAiTokens30d", childAiTokens30d);
        out.put("childAiCostUsd30d", childAiCostUsd30d);
        out.put("childAiCostPerActiveChildUsd", childAiCostPerActiveChildUsd);
        out.put("calibration90d", calibration());
        out.put("metricDefinitions", definitions());
        return out;
    }

    /**
     * Does "80% likely to be right" come true about 80% of the time? One row per tenth of predicted chance. Compare
     * predicted with actual before changing any start value in K3TuningProperties.
     */
    private List<Map<String, Object>> calibration() {
        return jdbcTemplate.queryForList(
                "SELECT LEAST(FLOOR(q.predicted_p_correct * 10), 9) / 10 AS from_p, COUNT(*) AS answers, "
                        + "ROUND(AVG(q.predicted_p_correct), 3) AS predicted, ROUND(AVG(q.outcome_fraction), 3) AS actual "
                        + "FROM adaptive_served_questions q JOIN adaptive_quiz_sessions s ON s.id = q.session_id "
                        + "WHERE s.child_profile_id IS NOT NULL AND q.predicted_p_correct IS NOT NULL AND q.outcome_fraction IS NOT NULL "
                        + "AND q.attempt_evidence = 'CAREFUL' AND q.answered_at >= NOW() - INTERVAL '90 days' "
                        + "GROUP BY 1 ORDER BY 1");
    }

    private static Map<String, String> definitions() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("weeklyActiveRatio", "Active children with any adaptive session or mastery snapshot in the last 7 days / activeChildren.");
        d.put("d7ReturnRate", "Children whose first activity was >= 7 days ago and returned on or after day 7 / d7EligibleChildren (null when cohort is empty).");
        d.put("d30ReturnRate", "Children whose first activity was >= 30 days ago and returned on or after day 30 / d30EligibleChildren (null when cohort is empty).");
        d.put("daily10MinCompletionRate", "Share of active child-days reaching >= 600s across adaptive_served_questions and reading/writing mastery_snapshots.");
        d.put("deltaThetaPerPracticeHour", "Sum(delta_theta) / (Sum(clamped response_seconds) / 3600) across timed mastery_snapshots.");
        d.put("calibration90d", "Careful answers in the last 90 days grouped by predicted chance of success: the average prediction against the share that were right.");
        d.put("parentDigestOpenRate", "Distinct children with a parent OPENED digest event / children with recorded practice activity.");
        d.put("parentDigestComprehensionRate", "Share of parent comprehension check responses marked understood = TRUE.");
        d.put("childAiCostPerActiveChildUsd", "Estimated USD (Gemini Flash blended $0.30/1M tokens) strictly from ai_token_usage rows with child_profile_id IS NOT NULL / activeChildren.");
        return d;
    }

    private long queryLong(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value != null ? value : 0L;
    }

    private Map<String, Object> queryRow(String sql) {
        Map<String, Object> row = jdbcTemplate.queryForMap(sql);
        return row != null ? row : Map.of();
    }

    private static Double ratioOrNull(long numerator, long denominator) {
        return denominator <= 0 ? null : round4((double) numerator / denominator);
    }

    private static long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
