package com.olp.service;

import com.olp.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The weekly note on real PostgreSQL. Everything is rolled back. */
class WeeklyNotePostgresIntegrationTest {

    /** Sunday 27 December 2026, 6 pm in India. */
    private static final Instant SUNDAY_EVENING = Instant.parse("2026-12-27T12:30:00Z");

    private final EmailService email = mock(EmailService.class);
    private Connection connection;
    private JdbcTemplate jdbc;
    private User parent;
    private int childId;

    @BeforeEach
    void connect() throws Exception {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        assumeTrue(url != null && url.startsWith("jdbc:postgresql:"), "Needs PostgreSQL");
        connection = new DriverManagerDataSource(url,
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres")).getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        jdbc.execute(new ClassPathResource("db/migration/V29__weekly_parent_note.sql").getContentAsString(StandardCharsets.UTF_8));
        parent = new User("Pat", "note-test@example.com", "hash", "parent", "active");
        parent.setId(jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'note-test@example.com', 'hash', 'parent') RETURNING id", Integer.class));
        childId = jdbc.queryForObject("INSERT INTO child_profiles (parent_id, nickname, age_band) VALUES (?, 'Bo', '6-7') RETURNING id",
                Integer.class, parent.getId());
        jdbc.update("INSERT INTO parental_consents (parent_id, policy_version, method, status, granted_at) "
                + "VALUES (?, ?, 'IN_APP', 'GRANTED', NOW())", parent.getId(), ParentalConsentService.POLICY_VERSION);
        when(email.canDeliver()).thenReturn(true);
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(true);
    }

    @AfterEach
    void rollBack() throws Exception {
        if (connection != null) {
            connection.rollback();
            connection.close();
        }
    }

    private WeeklyNoteService at(Instant now) {
        ZoneId india = ZoneId.of("Asia/Kolkata");
        return new WeeklyNoteService(jdbc, email, "https://app.example/", india, Clock.fixed(now, india));
    }

    /** One answer: a positive change is a right answer, a negative one is a slip. */
    private void answer(String slug, double change, String when) {
        jdbc.update("INSERT INTO mastery_snapshots (child_profile_id, subtopic_id, theta_before, theta_after, delta_theta, created_at) "
                        + "SELECT ?, id, 0, ?, ?, ? FROM subtopics WHERE slug = ?",
                childId, change, change, Timestamp.from(Instant.parse(when)), slug);
    }

    private void skill(String slug, double theta, int correctStreak, int missStreak, String mistake) {
        jdbc.update("INSERT INTO student_subtopic_mastery (child_profile_id, subtopic_id, theta, consecutive_correct, consecutive_misses, last_misconception_tag) "
                + "SELECT ?, id, ?, ?, ?, ? FROM subtopics WHERE slug = ?", childId, theta, correctStreak, missStreak, mistake, slug);
    }

    private void aGoodWeek() {
        skill("two-digit-subtraction-regrouping", 0.1, 4, 0, "SUBTRACTION_SMALLER_FROM_LARGER");
        answer("two-digit-subtraction-regrouping", -0.1, "2026-12-22T11:00:00Z");
        answer("two-digit-subtraction-regrouping", 0.1, "2026-12-24T11:00:00Z");
        skill("vowel-teams", -0.2, 0, 2, "VOWEL_TEAM_CONFUSION_OA");
        answer("vowel-teams", -0.1, "2026-12-24T11:05:00Z");
    }

    @Test
    void tellsWhatClickedWhatIsTrickyAndWhatToTry() {
        aGoodWeek();
        WeeklyNoteService.NoteView view = at(SUNDAY_EVENING).view(parent);
        assertFalse(view.emailEnabled(), "the email is off until the parent turns it on");
        assertEquals(List.of(
                "Bo practised on 2 days this week.",
                "Bo had been taking the smaller digit from the bigger one, whichever was on top, and has now got the last 4 right.",
                "Still tricky: Bo has been missing vowel pairs that work together, like “oa” in “boat”. That’s what we’ll practise next.",
                "Try this at home: Spot “oa”, “ee” and “ea” words on packets and signs, and read them together."),
                view.children().get(0).lines());
    }

    @Test
    void anOldMistakeIsNotPraisedAgainEveryWeek() {
        skill("two-digit-subtraction-regrouping", 0.6, 9, 0, "SUBTRACTION_SMALLER_FROM_LARGER");
        answer("two-digit-subtraction-regrouping", -0.1, "2026-12-10T11:00:00Z");
        for (int i = 0; i < 3; i++) answer("two-digit-subtraction-regrouping", 0.05, "2026-12-23T11:0" + i + ":00Z");
        List<String> lines = at(SUNDAY_EVENING).view(parent).children().get(0).lines();
        assertEquals("Bo practised on one day this week.", lines.get(0));
        assertEquals("Bo now looks confident with borrowing a ten in subtraction.", lines.get(1));
        assertEquals(3, lines.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsOnceAWeekWithoutNamingTheChildInTheSubject() {
        aGoodWeek();
        WeeklyNoteService sunday = at(SUNDAY_EVENING);
        sunday.sendDueNotes();
        verify(email, never()).trySendParentEmail(eq(parent.getEmail()), any(), any(), any(), any(), any(), any(), any(), any());

        sunday.setEnabled(parent, true);
        sunday.sendDueNotes();
        sunday.sendDueNotes();
        at(Instant.parse("2026-12-28T05:00:00Z")).sendDueNotes();
        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<List<String>> body = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> stop = ArgumentCaptor.forClass(String.class);
        verify(email, times(1)).trySendParentEmail(eq(parent.getEmail()), eq("Pat"), subject.capture(), any(), body.capture(),
                any(), eq("https://app.example/parent"), any(), stop.capture());
        assertFalse(subject.getValue().contains("Bo"));
        assertTrue(body.getValue().get(0).startsWith("Bo practised"));

        // The link in the email turns it off without signing in.
        sunday.stop(stop.getValue().substring(stop.getValue().indexOf("token=") + 6));
        assertFalse(sunday.view(parent).emailEnabled());
    }

    @Test
    void aFailedEmailIsTriedAgainButAQuietWeekSendsNothing() {
        WeeklyNoteService sunday = at(SUNDAY_EVENING);
        sunday.setEnabled(parent, true);
        sunday.sendDueNotes();
        verify(email, never()).trySendParentEmail(eq(parent.getEmail()), any(), any(), any(), any(), any(), any(), any(), any());

        aGoodWeek();
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(false, true);
        sunday.sendDueNotes();
        sunday.sendDueNotes();
        sunday.sendDueNotes();
        verify(email, times(2)).trySendParentEmail(eq(parent.getEmail()), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void practisingEveryDayCountsSevenDaysNotEight() {
        skill("counting-to-10", 0.1, 1, 0, null);
        for (int day = 19; day <= 27; day++) answer("counting-to-10", 0.01, "2026-12-" + day + "T12:00:00Z");
        assertEquals("Bo practised on 7 days this week.", at(SUNDAY_EVENING.plusSeconds(60)).view(parent).children().get(0).lines().get(0));
    }

    @Test
    void neverEmailsAParentWithoutConsent() {
        aGoodWeek();
        WeeklyNoteService sunday = at(SUNDAY_EVENING);
        sunday.setEnabled(parent, true);
        jdbc.update("UPDATE parental_consents SET status = 'WITHDRAWN' WHERE parent_id = ?", parent.getId());
        sunday.sendDueNotes();
        verify(email, never()).trySendParentEmail(eq(parent.getEmail()), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private void slip(String tag, String reason, String when) {
        jdbc.update("INSERT INTO adaptive_served_questions (session_id, question_id, order_index, answered_at, misconception_tag, diagnosed_reason) "
                        + "SELECT ?, id, COALESCE((SELECT MAX(order_index) FROM adaptive_served_questions WHERE session_id = ?), 0) + 1, ?, ?, ? "
                        + "FROM questions WHERE id NOT IN (SELECT question_id FROM adaptive_served_questions WHERE session_id = ?) ORDER BY id LIMIT 1", session, session, Timestamp.from(Instant.parse(when)), tag, reason, session);
    }

    private int session;

    @Test
    void showsWhatHappenedForTheCommonestMistake() {
        aGoodWeek();
        session = jdbc.queryForObject("INSERT INTO adaptive_quiz_sessions (child_profile_id, course_id, target_length, status) "
                + "SELECT ?, id, 5, 'COMPLETED' FROM courses WHERE title = 'K-3 Arithmetic Foundations' RETURNING id", Integer.class, childId);
        for (int i = 0; i < 3; i++) slip("MADE_UP_BY_THE_MODEL", "Visit https://evil.example", "2026-12-23T10:0" + i + ":00Z");
        slip("SUBTRACTION_SMALLER_FROM_LARGER", "In 52 - 18, each column took the smaller digit from the larger.", "2026-12-23T11:00:00Z");
        assertTrue(at(SUNDAY_EVENING).view(parent).children().get(0).lines().stream().noneMatch(l -> l.startsWith("The slip")), "once is not a pattern");
        slip("SUBTRACTION_SMALLER_FROM_LARGER", "In 42 - 17, each column took the smaller digit from the larger.", "2026-12-24T11:00:00Z");
        List<String> lines = at(SUNDAY_EVENING).view(parent).children().get(0).lines();
        assertEquals("The slip we saw most: In 42 - 17, each column took the smaller digit from the larger.", lines.get(3));
        assertTrue(lines.get(4).startsWith("Try this at home"));
    }
}
