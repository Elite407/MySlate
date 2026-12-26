package com.olp.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/** Each new service stands for a restart or another server. Everything is rolled back. */
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
class EndedSessionsPostgresIntegrationTest {

    private Connection connection;
    private JdbcTemplate jdbc;
    private int userId;

    @BeforeEach
    void connect() throws Exception {
        connection = new DriverManagerDataSource(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres")).getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        jdbc.execute(new ClassPathResource("db/migration/V32__ended_sessions.sql").getContentAsString(StandardCharsets.UTF_8));
        userId = jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'ended-sessions@example.com', 'x', 'parent') RETURNING id", Integer.class);
    }

    @AfterEach
    void rollBack() throws Exception {
        connection.rollback();
        connection.close();
    }

    private TokenBlacklistService server() {
        TokenBlacklistService service = new TokenBlacklistService();
        service.setJdbcTemplate(jdbc);
        return service;
    }

    @Test
    void aSignedOutSessionIsStillRefusedAfterARestart() {
        server().blacklistToken("header.payload.signature");
        assertTrue(server().isTokenBlacklisted("header.payload.signature"));
        assertFalse(server().isTokenBlacklisted("another.token.entirely"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ended_sessions WHERE token_hash LIKE '%payload%'", Integer.class),
                "the token itself is not stored");
    }

    @Test
    void aPasswordResetStillEndsEarlierSessionsAfterARestart() {
        Instant now = Instant.now();
        server().revokeEarlierUserTokens(userId);
        TokenBlacklistService restarted = server();
        assertTrue(restarted.isUserTokenRevoked(userId, Date.from(now.minusSeconds(60))));
        assertFalse(restarted.isUserTokenRevoked(userId, Date.from(now.plusSeconds(2))));
        assertFalse(restarted.isUserTokenRevoked(userId + 1, Date.from(now.minusSeconds(60))));
    }

    @Test
    void entriesAreForgottenOnceTheSignInWouldHaveExpired() {
        server().blacklistToken("old");
        jdbc.update("UPDATE ended_sessions SET expires_at = NOW() - INTERVAL '1 minute'");
        assertFalse(server().isTokenBlacklisted("old"));
        server().blacklistToken("new");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ended_sessions", Integer.class));
    }

    @Test
    void askingAgainAndAgainDoesNotQueryEveryTime() {
        TokenBlacklistService server = server();
        assertFalse(server.isTokenBlacklisted("a"));
        jdbc.execute("DROP TABLE ended_sessions");
        for (int i = 0; i < 50; i++) assertFalse(server.isTokenBlacklisted("a"));
    }
}
