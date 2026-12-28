package com.olp.controller;

import com.olp.service.PilotMetricsService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Option B (#40): Executes PilotTelemetryController's real SQL queries against PostgreSQL
 * (runs in CI where SPRING_DATASOURCE_URL points at the initialized Postgres 16 container).
 * Every mutation runs inside a single rolled-back connection transaction.
 */
class PilotTelemetryPostgresIntegrationTest {

    @Test
    void executesAllCohortAndCostQueriesAgainstRealPostgreSql() throws SQLException {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        assumeTrue(url != null && url.startsWith("jdbc:postgresql:"),
                "Skipping Postgres integration test outside PostgreSQL CI environment");

        String user = System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres");
        String pass = System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres");
        DriverManagerDataSource ds = new DriverManagerDataSource(url, user, pass);

        try (Connection conn = ds.getConnection()) {
            conn.setAutoCommit(false);
            try {
                JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(conn, true));

                // Clean baseline within rolled-back transaction so counts are exact.
                jdbc.update("DELETE FROM parent_digest_events");
                jdbc.update("DELETE FROM mastery_snapshots");
                jdbc.update("DELETE FROM ai_token_usage");
                jdbc.update("DELETE FROM child_safety_events");
                jdbc.update("DELETE FROM adaptive_served_questions");
                jdbc.update("DELETE FROM adaptive_quiz_sessions");
                jdbc.update("DELETE FROM child_profiles");

                Map<String, Object> empty = new PilotTelemetryController(new PilotMetricsService(jdbc)).summary();
                assertNull(empty.get("weeklyActiveRatio"));
                assertNull(empty.get("d7ReturnRate"));
                assertNull(empty.get("d30ReturnRate"));
                assertNull(empty.get("daily10MinCompletionRate"));
                assertNull(empty.get("deltaThetaPerPracticeHour"));
                assertNull(empty.get("childAiCostPerActiveChildUsd"));

                Integer parentId = jdbc.queryForObject(
                        "INSERT INTO users (name, email, email_verified, password_hash, role, account_status) "
                                + "VALUES ('Pilot Parent', 'pilot-test@example.com', TRUE, 'hash', 'parent', 'active') RETURNING id",
                        Integer.class);
                Integer courseId = jdbc.queryForObject("SELECT id FROM courses WHERE is_deleted = FALSE LIMIT 1", Integer.class);
                Integer subtopicId = jdbc.queryForObject("SELECT id FROM subtopics LIMIT 1", Integer.class);
                Integer questionId = jdbc.queryForObject("SELECT id FROM questions LIMIT 1", Integer.class);

                Integer childOldReturned = jdbc.queryForObject(
                        "INSERT INTO child_profiles (parent_id, nickname, age_band, is_active) VALUES (?, 'Maya', '6-7', TRUE) RETURNING id",
                        Integer.class, parentId);
                Integer childOldChurned = jdbc.queryForObject(
                        "INSERT INTO child_profiles (parent_id, nickname, age_band, is_active) VALUES (?, 'Leo', '6-7', TRUE) RETURNING id",
                        Integer.class, parentId);
                Integer childNewToday = jdbc.queryForObject(
                        "INSERT INTO child_profiles (parent_id, nickname, age_band, is_active) VALUES (?, 'Sam', '4-5', TRUE) RETURNING id",
                        Integer.class, parentId);

                // childOldReturned: first activity 35d ago, returned 2d ago (counts in D7 and D30!)
                Integer s1 = jdbc.queryForObject(
                        "INSERT INTO adaptive_quiz_sessions (child_profile_id, course_id, target_length, status, created_at, updated_at) "
                                + "VALUES (?, ?, 6, 'COMPLETED', NOW() - INTERVAL '35 days', NOW() - INTERVAL '35 days') RETURNING id",
                        Integer.class, childOldReturned, courseId);
                jdbc.update(
                        "INSERT INTO adaptive_served_questions (session_id, question_id, order_index, response_seconds, served_at, answered_at) "
                                + "VALUES (?, ?, 1, 700, NOW() - INTERVAL '2 days', NOW() - INTERVAL '2 days')",
                        s1, questionId);

                // childOldChurned: first activity 12d ago only (counts in D7 eligible, NOT returned, NOT D30 eligible!)
                jdbc.update(
                        "INSERT INTO adaptive_quiz_sessions (child_profile_id, course_id, target_length, status, created_at, updated_at) "
                                + "VALUES (?, ?, 6, 'IN_PROGRESS', NOW() - INTERVAL '12 days', NOW() - INTERVAL '12 days')",
                        childOldChurned, courseId);

                // childNewToday: first activity today (excluded from D7 and D30 cohorts!)
                jdbc.update(
                        "INSERT INTO adaptive_quiz_sessions (child_profile_id, course_id, target_length, status, created_at, updated_at) "
                                + "VALUES (?, ?, 6, 'COMPLETED', NOW(), NOW())",
                        childNewToday, courseId);

                // Reading & Writing snapshots + theta delta + 2nd child-day (< 600s)
                jdbc.update(
                        "INSERT INTO mastery_snapshots (child_profile_id, subtopic_id, course_id, theta_before, theta_after, delta_theta, source, response_seconds, created_at) "
                                + "VALUES (?, ?, ?, 0.000, 0.250, 0.250, 'K-3 READING', 300, NOW() - INTERVAL '1 day')",
                        childOldReturned, subtopicId, courseId);
                jdbc.update(
                        "INSERT INTO mastery_snapshots (child_profile_id, subtopic_id, course_id, theta_before, theta_after, delta_theta, source, response_seconds, created_at) "
                                + "VALUES (?, ?, ?, 0.250, 0.500, 0.250, 'K-3 WRITING', 1500, NOW() - INTERVAL '2 days')",
                        childOldReturned, subtopicId, courseId);

                // Parent digest: 1 child opened out of 3 active learners; 1 of 2 comprehension checks understood.
                jdbc.update("INSERT INTO parent_digest_events (parent_id, child_profile_id, event_type) VALUES (?, ?, 'OPENED')",
                        parentId, childOldReturned);
                jdbc.update("INSERT INTO parent_digest_events (parent_id, child_profile_id, event_type, understood) VALUES (?, ?, 'COMPREHENSION_CHECK', TRUE)",
                        parentId, childOldReturned);
                jdbc.update("INSERT INTO parent_digest_events (parent_id, child_profile_id, event_type, understood) VALUES (?, ?, 'COMPREHENSION_CHECK', FALSE)",
                        parentId, childOldChurned);

                // AI token usage: child usage = 1,000,000 tokens ($0.30); usage without a child = 5,000,000 tokens (must NOT leak!).
                jdbc.update(
                        "INSERT INTO ai_token_usage (user_id, child_profile_id, feature, provider, prompt_tokens, completion_tokens, used_byok) "
                                + "VALUES (?, ?, 'K3_CHILD_DIAGNOSIS', 'GEMINI', 600000, 400000, FALSE)",
                        parentId, childOldReturned);
                jdbc.update(
                        "INSERT INTO ai_token_usage (user_id, child_profile_id, feature, provider, prompt_tokens, completion_tokens, used_byok) "
                                + "VALUES (?, NULL, 'NO_CHILD', 'GEMINI', 3000000, 2000000, FALSE)",
                        parentId);

                assertTrue(new SlateRewardsController(jdbc)
                        .rewards(new com.olp.security.ChildPrincipal(childOldReturned, parentId, "6-7"), "Asia/Kolkata")
                        .practiceDays() >= 1);

                Map<String, Object> out = new PilotTelemetryController(new PilotMetricsService(jdbc)).summary();

                assertEquals(1L, out.get("activeFamilies"));
                assertEquals(3L, out.get("activeChildren"));
                assertEquals(2L, out.get("d7EligibleChildren"));
                assertEquals(1L, out.get("d7ReturnedChildren"));
                assertEquals(0.5, out.get("d7ReturnRate"));
                assertEquals(1L, out.get("d30EligibleChildren"));
                assertEquals(1L, out.get("d30ReturnedChildren"));
                assertEquals(1.0, out.get("d30ReturnRate"));
                assertEquals(2L, out.get("weeklyActiveChildren"));
                assertEquals(0.6667, out.get("weeklyActiveRatio"));
                assertEquals(2L, out.get("activeChildDays"));
                assertEquals(1L, out.get("daily10MinCompletedDays"));
                assertEquals(0.5, out.get("daily10MinCompletionRate"));
                assertEquals(0.5, out.get("measuredPracticeHours"));
                assertEquals(1.0, out.get("deltaThetaPerPracticeHour"));
                assertEquals(1L, out.get("readingAttempts30d"));
                assertEquals(1L, out.get("writingAttempts30d"));
                assertEquals(0.3333, out.get("parentDigestOpenRate"));
                assertEquals(0.5, out.get("parentDigestComprehensionRate"));
                assertEquals(1_000_000L, out.get("childAiTokens30d"));
                assertEquals(0.3, out.get("childAiCostUsd30d"));
                assertEquals(0.1, out.get("childAiCostPerActiveChildUsd"));
            } finally {
                conn.rollback();
            }
        }
    }
}
