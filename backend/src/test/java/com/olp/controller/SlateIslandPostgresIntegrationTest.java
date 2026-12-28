package com.olp.controller;

import com.olp.controller.SlateIslandController.Stage;
import com.olp.security.ChildPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.access.AccessDeniedException;

import java.sql.Connection;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Pip's island on real PostgreSQL. Everything is rolled back. */
class SlateIslandPostgresIntegrationTest {

    private Connection connection;
    private JdbcTemplate jdbc;
    private ChildPrincipal bo;

    @BeforeEach
    void connect() throws Exception {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        assumeTrue(url != null && url.startsWith("jdbc:postgresql:"), "Needs PostgreSQL");
        connection = new DriverManagerDataSource(url,
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres")).getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        int parent = jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'island-test@example.com', 'hash', 'parent') RETURNING id", Integer.class);
        int child = jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, 'Bo', '4-5') RETURNING id",
                Integer.class, parent);
        bo = new ChildPrincipal(child, parent, "4-5");
    }

    @AfterEach
    void rollBack() throws Exception {
        if (connection != null) {
            connection.rollback();
            connection.close();
        }
    }

    private void answer(String slug, double change, double after) {
        jdbc.update("INSERT INTO mastery_snapshots (child_profile_id, subtopic_id, theta_before, theta_after, delta_theta) "
                + "SELECT ?, id, ?, ?, ? FROM subtopics WHERE slug = ?", bo.childProfileId(), after - change, after, change, slug);
    }

    private Map<String, Stage> island() {
        return new SlateIslandController(jdbc).island(bo).stream()
                .collect(Collectors.toMap(SlateIslandController.IslandItem::skill, SlateIslandController.IslandItem::stage));
    }

    @Test
    void showsTheChildsOwnAgeRangeAndAnythingTheyHavePractised() {
        assertEquals(Stage.NONE, island().get("counting-to-10"));
        assertFalse(island().containsKey("division-equal-sharing"));
        answer("division-equal-sharing", 0.1, 0.1);
        assertEquals(Stage.STARTED, island().get("division-equal-sharing"));
    }

    @Test
    void whatIsBuiltStaysBuiltWhenTheScoreDrops() {
        answer("counting-to-10", 0.2, 0.4);
        answer("counting-to-10", 0.1, 0.5);
        assertEquals(Stage.STARTED, island().get("counting-to-10"), "two lucky answers are not enough");
        answer("counting-to-10", 0.1, 0.6);
        assertEquals(Stage.BUILT, island().get("counting-to-10"));
        for (int i = 0; i < 8; i++) answer("counting-to-10", -0.2, 0.4 - i * 0.2);
        assertEquals(Stage.BUILT, island().get("counting-to-10"));
    }

    @Test
    void theBarFollowsTheChildsAge() {
        for (int i = 0; i < 3; i++) answer("letter-sounds", 0.05, -0.50 + i * 0.05);
        assertEquals(Stage.BUILT, island().get("letter-sounds"), "well above where a 4-year-old starts");
        for (int i = 0; i < 3; i++) answer("cvc-short-vowels", 0.01, -0.58 + i * 0.01);
        assertEquals(Stage.STARTED, island().get("cvc-short-vowels"));
    }

    @Test
    void needsAChildSession() {
        assertThrows(AccessDeniedException.class, () -> new SlateIslandController(jdbc).island(null));
    }
}
