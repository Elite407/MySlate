package com.olp.service;

import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.User;
import com.olp.event.ChildSafetyRecordedEvent;
import com.olp.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Consent, erasure, safety emails and the demo family on real PostgreSQL. Everything is rolled back. */
class FamilyPrivacyPostgresIntegrationTest {

    private final EmailService email = mock(EmailService.class);
    private Connection connection;
    private JdbcTemplate jdbc;
    private User parent;

    @BeforeEach
    void connect() throws Exception {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        assumeTrue(url != null && url.startsWith("jdbc:postgresql:"), "Needs PostgreSQL");
        connection = new DriverManagerDataSource(url,
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres")).getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        parent = new User("Pat", "privacy-test@example.com", "hash", "parent", "active");
        parent.setId(jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'privacy-test@example.com', 'hash', 'parent') RETURNING id", Integer.class));
        when(email.canDeliver()).thenReturn(true);
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any())).thenReturn(true);
    }

    @AfterEach
    void rollBack() throws Exception {
        if (connection != null) {
            connection.rollback();
            connection.close();
        }
    }

    private ParentalConsentService consent(boolean byEmail) {
        return new ParentalConsentService(jdbc, email, byEmail, "https://app.example/");
    }

    private int newChild(String nickname) {
        return jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, ?, '6-7') RETURNING id",
                Integer.class, parent.getId(), nickname);
    }

    @Test
    void consentCountsOnlyAfterTheEmailedLinkIsUsedOnce() {
        ParentalConsentService consent = consent(true);
        assertEquals("PENDING", consent.request(parent, true, ParentalConsentService.POLICY_VERSION).status());
        assertThrows(ResponseStatusException.class, () -> consent.requireGranted(parent));
        assertThrows(ResponseStatusException.class,
                () -> consent.request(parent, true, ParentalConsentService.POLICY_VERSION), "one email a minute");

        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(email).sendParentEmail(eq("privacy-test@example.com"), any(), any(), any(), any(), any(), link.capture());
        assertTrue(link.getValue().startsWith("https://app.example/consent/confirm?token="));
        String token = link.getValue().substring(link.getValue().indexOf('=') + 1);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM parental_consents WHERE token_hash = ?", Integer.class, token),
                "only a hash is stored");

        consent.confirm(token);
        consent.requireGranted(parent);
        assertThrows(IllegalArgumentException.class, () -> consent.confirm(token), "single use");
    }

    @Test
    void expiredLinksAndMissingEmailNeverGrantConsent() {
        ParentalConsentService consent = consent(true);
        consent.request(parent, true, ParentalConsentService.POLICY_VERSION);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(email).sendParentEmail(any(), any(), any(), any(), any(), any(), link.capture());
        jdbc.update("UPDATE parental_consents SET token_expires_at = NOW() - INTERVAL '1 minute', "
                + "requested_at = NOW() - INTERVAL '3 days' WHERE parent_id = ?", parent.getId());
        assertThrows(IllegalArgumentException.class,
                () -> consent.confirm(link.getValue().substring(link.getValue().indexOf('=') + 1)));

        when(email.canDeliver()).thenReturn(false);
        assertThrows(ResponseStatusException.class, () -> consent.request(parent, true, ParentalConsentService.POLICY_VERSION));
        assertEquals("NONE", consent.status(parent).status());
    }

    @Test
    void withdrawingConsentErasesEveryChildAndTheirLearningData() {
        ParentalConsentService consent = consent(false);
        consent.request(parent, true, ParentalConsentService.POLICY_VERSION);
        int child = newChild("Kit");
        jdbc.update("UPDATE child_profiles SET is_active = FALSE WHERE id = ?", child);
        jdbc.update("INSERT INTO child_safety_events (child_profile_id, category) VALUES (?, 'CHILD_DISTRESS')", child);
        FamilyPrivacyService privacy = new FamilyPrivacyService(jdbc, mock(UserRepository.class),
                new BCryptPasswordEncoder(4), mock(TokenBlacklistService.class), consent);

        assertEquals(1, privacy.children(parent).size(), "archived children can still be erased");
        assertEquals(1, ((List<?>) privacy.export(parent, child).get("safetyAlerts")).size());
        assertThrows(IllegalArgumentException.class, () -> privacy.withdrawConsent(parent, "yes"));
        privacy.withdrawConsent(parent, "DELETE");

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM child_safety_events WHERE child_profile_id = ?", Integer.class, child));
        assertTrue(privacy.children(parent).isEmpty());
        assertThrows(ResponseStatusException.class, () -> consent.requireGranted(parent));
    }

    @Test
    void distressIsEmailedOnceWithoutTheChildsNickname() {
        int child = newChild("Zebedee");
        ChildSafetyAlertEmailListener listener = new ChildSafetyAlertEmailListener(jdbc, email, "https://app.example");
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(child, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(child, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(child, ChildSafetyEvent.CATEGORY_PROMPT_INJECTION));

        verify(email, times(1)).trySendParentEmail(eq("privacy-test@example.com"), eq("Pat"),
                eq("Please check in with your child"), any(),
                argThat(text -> !text.toString().contains("Zebedee")), any(), eq("https://app.example/parent"));
    }

    @Test
    void theDemoFamilyCanBeRebuiltAndMatchesTheSeedFile() throws Exception {
        String sql = new ClassPathResource("db/demo/demo-family.sql").getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(sql);
        jdbc.execute(sql);
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM child_profiles c JOIN users u ON u.id = c.parent_id "
                + "WHERE u.email = ?", Integer.class, DemoFamilyService.EMAIL));
        assertEquals(16, jdbc.queryForObject("SELECT COUNT(*) FROM student_subtopic_mastery m JOIN child_profiles c "
                + "ON c.id = m.child_profile_id JOIN users u ON u.id = c.parent_id WHERE u.email = ?", Integer.class, DemoFamilyService.EMAIL),
                "every demo skill still exists in the curriculum");
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM family_payments p JOIN family_subscriptions f "
                + "ON f.id = p.subscription_id JOIN users u ON u.id = f.parent_id WHERE f.status = 'ACTIVE' AND u.email = ?",
                Integer.class, DemoFamilyService.EMAIL), "one simulated plan with its receipts, however often it is rebuilt");
        assertTrue(sql.contains(ParentalConsentService.POLICY_VERSION), "demo consent matches the current policy");
        assertTrue(java.nio.file.Files.readString(java.nio.file.Path.of("../db/03-seed.sql")).replace("\r\n", "\n")
                .contains(sql.replace("\r\n", "\n").strip()));
    }
}
