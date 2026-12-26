package com.olp.service;

import com.olp.config.K3TuningProperties;
import com.olp.entity.ChildProfile;
import com.olp.entity.Question;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.QuestionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Answers that arrive together must all count. Commits real rows, so it removes them afterwards. */
@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
@Import({MasteryService.class, K3TuningProperties.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConcurrentMasteryPostgresIntegrationTest {

    private static final int ANSWERS = 24;

    @Autowired private MasteryService mastery;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChildProfileRepository children;
    @Autowired private QuestionRepository questions;
    @Autowired private PlatformTransactionManager transactions;

    private Integer parentId;
    private Integer questionId;
    private final List<Integer> childIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        parentId = jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role, account_status) "
                + "VALUES ('Pat', 'concurrent-mastery@example.com', 'x', 'parent', 'active') RETURNING id", Integer.class);
        for (String name : List.of("Bo", "Kit", "Sam", "Ash")) {
            childIds.add(jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, ?, '6-7') RETURNING id",
                    Integer.class, parentId, name));
        }
        // A copy of a real question, with no statistics yet: the first answers race to create them.
        questionId = jdbc.queryForObject("INSERT INTO questions (course_id, question_text, question_type, correct_answer, difficulty) "
                + "SELECT course_id, 'concurrent test', question_type, correct_answer, difficulty FROM questions q "
                + "WHERE EXISTS (SELECT 1 FROM question_subtopics WHERE question_id = q.id) ORDER BY id LIMIT 1 RETURNING id", Integer.class);
        jdbc.update("INSERT INTO question_subtopics (question_id, subtopic_id) SELECT ?, MIN(id) FROM subtopics WHERE band IS NOT NULL", questionId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM questions WHERE id = ?", questionId);
        jdbc.update("DELETE FROM users WHERE id = ?", parentId);
    }

    @Test
    void everyAnswerToOneQuestionIsCounted() throws Exception {
        answerTogether(i -> childIds.get(i % childIds.size()));

        var stats = jdbc.queryForMap("SELECT times_served, times_correct, response_samples, avg_seconds FROM question_stats WHERE question_id = ?", questionId);
        assertEquals(ANSWERS, stats.get("times_served"));
        assertEquals(ANSWERS, stats.get("times_correct"));
        assertEquals(ANSWERS, stats.get("response_samples"));
        assertEquals(0, new BigDecimal("8").compareTo((BigDecimal) stats.get("avg_seconds")));
        assertEquals(ANSWERS, attempts());
    }

    @Test
    void everyAnswerFromOneChildIsCounted() throws Exception {
        answerTogether(i -> childIds.get(0));
        assertEquals(ANSWERS, attempts());
        // Each answer starts from the score the one before it left.
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT theta_before, LAG(theta_after) OVER (ORDER BY theta_after) AS previous "
                + "FROM mastery_snapshots WHERE child_profile_id = ?) s WHERE previous IS NOT NULL AND previous <> theta_before", Integer.class, childIds.get(0)));
    }

    private int attempts() {
        return jdbc.queryForObject("SELECT SUM(m.attempts) FROM student_subtopic_mastery m JOIN child_profiles c ON c.id = m.child_profile_id WHERE c.parent_id = ?",
                Integer.class, parentId);
    }

    private void answerTogether(java.util.function.IntFunction<Integer> childFor) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (int i = 0; i < ANSWERS; i++) {
                Integer childId = childFor.apply(i);
                results.add(pool.submit(() -> {
                    start.await();
                    new TransactionTemplate(transactions).executeWithoutResult(status -> {
                        ChildProfile child = children.findById(childId).orElseThrow();
                        Question question = questions.findById(questionId).orElseThrow();
                        mastery.expectedSeconds(question); // As a real answer does: loads the numbers before they are locked.
                        mastery.recordOutcome(MasteryService.Learner.child(child), question, BigDecimal.ONE, 8, AttemptEvidence.CAREFUL, null);
                    });
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> result : results) result.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }
}
