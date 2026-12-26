package com.olp.service;

import com.olp.entity.ChildSafetyEvent;
import com.olp.event.ChildSafetyRecordedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.TaskScheduler;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Safety emails on real PostgreSQL. Commits rows, so two senders can compete for them, and removes them afterwards. */
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
class ChildSafetyAlertEmailPostgresIntegrationTest {

    private static final String DISTRESS = ChildSafetyEvent.CATEGORY_CHILD_DISTRESS;

    private final EmailService email = mock(EmailService.class);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private DriverManagerDataSource database;
    private JdbcTemplate jdbc;
    private int parentId;
    private int childId;

    @BeforeEach
    void setUp() throws Exception {
        database = new DriverManagerDataSource(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres"));
        jdbc = new JdbcTemplate(database);
        jdbc.execute(new ClassPathResource("db/migration/V31__safety_email_retries.sql").getContentAsString(StandardCharsets.UTF_8));
        parentId = jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'safety-email@example.com', 'x', 'parent') RETURNING id", Integer.class);
        childId = jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, 'Zebedee', '6-7') RETURNING id",
                Integer.class, parentId);
        when(email.canDeliver()).thenReturn(true);
        delivers(true);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM users WHERE id = ?", parentId);
    }

    /** A new object remembers nothing, like a server that has just started. */
    private ChildSafetyAlertEmailListener server() {
        return new ChildSafetyAlertEmailListener(jdbc, email, new DataSourceTransactionManager(database), scheduler, "https://app.example/");
    }

    private int alert(String category) {
        return jdbc.queryForObject("INSERT INTO child_safety_events (child_profile_id, category, email_status, email_next_at) "
                + "VALUES (?, ?, 'PENDING', NOW() - INTERVAL '1 second') RETURNING id", Integer.class, childId, category);
    }

    private void record(int eventId) {
        server().onSafetyEvent(new ChildSafetyRecordedEvent(eventId, childId, DISTRESS));
    }

    private void waitIsOver(int eventId) {
        jdbc.update("UPDATE child_safety_events SET email_next_at = NOW() - INTERVAL '1 second' WHERE id = ?", eventId);
    }

    private String status(int eventId) {
        return jdbc.queryForObject("SELECT email_status FROM child_safety_events WHERE id = ?", String.class, eventId);
    }

    private void delivers(boolean sent) {
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any())).thenReturn(sent);
    }

    private void emailsSent(int count) {
        verify(email, times(count)).trySendParentEmail(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void distressIsEmailedOnceWithoutTheChildsNickname() {
        int first = alert(DISTRESS);
        int again = alert(DISTRESS);
        record(first);
        record(first);
        record(again);
        verify(email, times(1)).trySendParentEmail(eq("safety-email@example.com"), eq("Pat"), eq("Please check in with your child"),
                anyString(), argThat(text -> !text.toString().contains("Zebedee")), any(), eq("https://app.example/parent"));
        emailsSent(1);
        assertEquals("SENT", status(first));
        assertEquals("SKIPPED", status(again));

        int other = alert(ChildSafetyEvent.CATEGORY_PERSONAL_INFO);
        record(other);
        assertEquals("SENT", status(other), "a different concern is still emailed");
    }

    @Test
    void aFailedEmailIsSentLaterEvenAfterARestart() {
        delivers(false);
        int event = alert(DISTRESS);
        record(event);
        assertEquals("PENDING", status(event));
        ArgumentCaptor<Instant> when = ArgumentCaptor.forClass(Instant.class);
        verify(scheduler).schedule(any(Runnable.class), when.capture());
        assertTrue(when.getValue().isAfter(Instant.now().plusSeconds(60)));

        delivers(true);
        server().deliverDue();
        emailsSent(1);
        waitIsOver(event);
        server().onStartup();
        emailsSent(2);
        assertEquals("SENT", status(event));
    }

    @Test
    void givesUpAfterEightTriesOrADay() {
        delivers(false);
        int event = alert(DISTRESS);
        for (int i = 0; i < 10; i++) {
            waitIsOver(event);
            server().deliverDue();
        }
        emailsSent(8);
        assertEquals("FAILED", status(event));

        int old = alert(ChildSafetyEvent.CATEGORY_UNSAFE_CONTENT);
        jdbc.update("UPDATE child_safety_events SET created_at = NOW() - INTERVAL '2 days' WHERE id = ?", old);
        server().deliverDue();
        emailsSent(8);
        assertEquals("FAILED", status(old));
    }

    @Test
    void neverEmailsAnAlertTheParentHasSeenOrTheDemoFamily() {
        int seen = alert(DISTRESS);
        jdbc.update("UPDATE child_safety_events SET acknowledged_at = NOW() WHERE id = ?", seen);
        record(seen);
        assertEquals("SKIPPED", status(seen));

        int demoChild = jdbc.queryForObject("SELECT MIN(c.id) FROM child_profiles c JOIN users u ON u.id = c.parent_id WHERE u.email = ?",
                Integer.class, DemoFamilyService.EMAIL);
        int demo = jdbc.queryForObject("INSERT INTO child_safety_events (child_profile_id, category, email_status, email_next_at) "
                + "VALUES (?, ?, 'PENDING', NOW() - INTERVAL '1 second') RETURNING id", Integer.class, demoChild, DISTRESS);
        try {
            record(demo);
            assertEquals("SKIPPED", status(demo));
        } finally {
            jdbc.update("DELETE FROM child_safety_events WHERE id = ?", demo);
        }
        emailsSent(0);
    }

    @Test
    void waitsWhenEmailIsNotSetUp() {
        when(email.canDeliver()).thenReturn(false);
        int event = alert(DISTRESS);
        record(event);
        emailsSent(0);
        assertEquals("PENDING", status(event));
    }

    @Test
    void serversWorkingAtTheSameMomentSendOneEmail() throws Exception {
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            Thread.sleep(150);
            return true;
        });
        List<Integer> events = List.of(alert(DISTRESS), alert(DISTRESS), alert(DISTRESS));
        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 6; i++) {
            int event = events.get(i % 3);
            pool.submit(() -> {
                start.await();
                record(event);
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        emailsSent(1);
    }
}
