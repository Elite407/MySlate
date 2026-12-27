package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.config.K3TuningProperties;
import com.olp.dto.AdaptiveAnswerRequest;
import com.olp.dto.AdaptiveAnswerResponse;
import com.olp.security.ChildPrincipal;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.ServletWebRequest;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * What may happen while a child's mistake is being diagnosed. Every answer runs as a web request does, with
 * open-in-view on. Commits real rows, so it removes them afterwards.
 */
@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
@Import({AdaptiveQuizService.class, MasteryService.class, AutoGradingService.class, AiGuardrailService.class,
        K3TuningProperties.class, ObjectMapper.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AnswerDuringDiagnosisPostgresIntegrationTest {

    private static final LlmOrchestrationService.DiagnosticResult DIAGNOSIS = new LlmOrchestrationService.DiagnosticResult(
            false, null, "CONCEPT_PRACTICE_NEEDED", "for the parent", "Counting", "Try again slowly.", "PYTHON_AI", false);

    @Autowired private AdaptiveQuizService quiz;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private EntityManagerFactory emf;
    @MockBean private LlmOrchestrationService llm;
    @MockBean private ChildSafetyService childSafetyService;
    @SpyBean private MasteryService mastery;

    private Integer parentId;
    private Integer questionId;
    private Integer sessionId;
    private ChildPrincipal learner;

    @BeforeEach
    void serveOneQuestion() {
        parentId = jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role, account_status) "
                + "VALUES ('Pat', 'during-diagnosis@example.com', 'x', 'parent', 'active') RETURNING id", Integer.class);
        Integer childId = jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, 'Bo', '6-7') RETURNING id",
                Integer.class, parentId);
        learner = new ChildPrincipal(childId, parentId, "6-7");
        Integer skillId = jdbc.queryForObject("SELECT MIN(id) FROM subtopics WHERE band IS NOT NULL", Integer.class);
        questionId = jdbc.queryForObject("INSERT INTO questions (course_id, question_text, question_type, correct_answer, difficulty) "
                + "SELECT course_id, 'What is 3 + 4?', 'NUMERICAL', '7', 'easy' FROM subtopics WHERE id = ? RETURNING id", Integer.class, skillId);
        jdbc.update("INSERT INTO question_subtopics (question_id, subtopic_id) VALUES (?, ?)", questionId, skillId);
        jdbc.update("INSERT INTO student_subtopic_mastery (child_profile_id, subtopic_id, theta) VALUES (?, ?, 0)", childId, skillId);
        sessionId = jdbc.queryForObject("INSERT INTO adaptive_quiz_sessions (child_profile_id, course_id, target_length, questions_served) "
                + "SELECT ?, course_id, 5, 1 FROM questions WHERE id = ? RETURNING id", Integer.class, childId, questionId);
        jdbc.update("INSERT INTO adaptive_served_questions (session_id, question_id, order_index) VALUES (?, ?, 1)", sessionId, questionId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM adaptive_quiz_sessions WHERE id = ?", sessionId);
        jdbc.update("DELETE FROM questions WHERE id = ?", questionId);
        jdbc.update("DELETE FROM users WHERE id = ?", parentId);
    }

    @Test
    void noTransactionOrConnectionIsHeldWhileTheAiServiceAnswers() {
        AtomicBoolean transactionOpen = new AtomicBoolean(true);
        AtomicInteger connectionsInUse = new AtomicInteger(-1);
        whileDiagnosing(() -> {
            transactionOpen.set(TransactionSynchronizationManager.isActualTransactionActive());
            connectionsInUse.set(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections());
        });

        AdaptiveAnswerResponse reply = answer("8");

        assertFalse(transactionOpen.get());
        assertEquals(0, connectionsInUse.get());
        assertEquals("Try again slowly.", reply.getGentleHint());
        assertEquals(1, attempts());
        assertEquals("CONCEPT_PRACTICE_NEEDED", jdbc.queryForObject(
                "SELECT misconception_tag FROM adaptive_served_questions WHERE session_id = ?", String.class, sessionId));
    }

    @Test
    void aSecondAnswerDuringTheDiagnosisIsTheOnlyOneCounted() {
        AtomicBoolean first = new AtomicBoolean(true);
        whileDiagnosing(() -> {
            if (first.getAndSet(false)) CompletableFuture.supplyAsync(() -> answer("9")).join();
        });

        assertEquals("That question has already been answered",
                assertThrows(IllegalStateException.class, () -> answer("8")).getMessage());

        assertEquals(1, attempts());
        assertEquals("9", jdbc.queryForObject("SELECT submitted_answer FROM adaptive_served_questions WHERE session_id = ?", String.class, sessionId));
    }

    /** Both pass every check before either is saved. A two-second answer is a guess, which changes nothing on the session itself. */
    @Test
    void twoAnswersSavedAtTheSameMomentCountOnce() throws Exception {
        jdbc.update("INSERT INTO question_stats (question_id, elo_difficulty, times_served, avg_seconds, response_samples) VALUES (?, 0, 5, 60, 5)", questionId);
        whileDiagnosing(() -> { });
        for (String submitted : List.of("8", "7")) {
            jdbc.update("UPDATE adaptive_served_questions SET answered_at = NULL WHERE session_id = ?", sessionId);
            int before = attempts();
            CyclicBarrier bothChecked = new CyclicBarrier(2);
            doAnswer(call -> {
                bothChecked.await(20, TimeUnit.SECONDS);
                return call.callRealMethod();
            }).when(mastery).recordOutcome(any(), any(), any(), any(), any(), any());

            List<CompletableFuture<AdaptiveAnswerResponse>> taps = new ArrayList<>();
            for (int i = 0; i < 2; i++) taps.add(CompletableFuture.supplyAsync(() -> answer(submitted)));
            int refused = 0;
            for (CompletableFuture<AdaptiveAnswerResponse> tap : taps) {
                try {
                    tap.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    assertInstanceOf(ObjectOptimisticLockingFailureException.class, e.getCause());
                    refused++;
                }
            }
            assertEquals(1, refused, "answer " + submitted);
            assertEquals(before + 1, attempts(), "answer " + submitted);
        }
    }

    @Test
    void aSessionPausedOrCompletedDuringTheDiagnosisAcceptsNothing() {
        for (String status : List.of("PAUSED", "COMPLETED")) {
            jdbc.update("UPDATE adaptive_quiz_sessions SET status = 'IN_PROGRESS' WHERE id = ?", sessionId);
            whileDiagnosing(() -> jdbc.update(
                    "UPDATE adaptive_quiz_sessions SET status = ?, version = version + 1 WHERE id = ?", status, sessionId));

            assertThrows(IllegalStateException.class, () -> answer("8"));

            assertEquals(0, attempts());
            assertEquals(status, jdbc.queryForObject("SELECT status FROM adaptive_quiz_sessions WHERE id = ?", String.class, sessionId));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM adaptive_served_questions WHERE session_id = ? "
                    + "AND answered_at IS NULL AND submitted_answer IS NULL", Integer.class, sessionId));
        }
    }

    private void whileDiagnosing(Runnable meanwhile) {
        doAnswer(call -> {
            meanwhile.run();
            return DIAGNOSIS;
        }).when(llm).diagnoseAdaptiveMistake(any(), any(), any(), any(), any(), any());
    }

    private int attempts() {
        return jdbc.queryForObject("SELECT COALESCE(SUM(attempts), 0) FROM student_subtopic_mastery WHERE child_profile_id = ?",
                Integer.class, learner.childProfileId());
    }

    private AdaptiveAnswerResponse answer(String submitted) {
        AdaptiveAnswerRequest request = new AdaptiveAnswerRequest();
        request.setQuestionId(questionId);
        request.setSubmittedAnswer(submitted);
        request.setResponseSeconds(2);

        OpenEntityManagerInViewInterceptor openInView = new OpenEntityManagerInViewInterceptor();
        openInView.setEntityManagerFactory(emf);
        ServletWebRequest web = new ServletWebRequest(new MockHttpServletRequest());
        openInView.preHandle(web);
        try {
            return quiz.submitAnswerForChild(learner, sessionId, request);
        } finally {
            openInView.afterCompletion(web, null);
        }
    }
}
