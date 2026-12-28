package com.olp.service;

import com.olp.config.K3TuningProperties;
import com.olp.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One short note a week telling a parent what clicked, what is still tricky and one thing to try at home.
 *
 * <p>Parents always see it on their Progress page. The email is off until they turn it on, because it names
 * the child. Free hosting sleeps, so nothing here relies on being awake at an exact time: an hourly check
 * sends whatever is due between Sunday evening and Tuesday, and a unique row per week prevents repeats.</p>
 */
@Service
public class WeeklyNoteService {

    private static final Logger log = LoggerFactory.getLogger(WeeklyNoteService.class);
    private static final int MIN_ANSWERS_FOR_PROGRESS = 3;
    private static final int GOT_IT_STREAK = 2;
    private static final int MIN_REPEATS_FOR_EXAMPLE = 2;

    public record ChildNote(Integer childId, String nickname, List<String> lines) {}

    public record NoteView(boolean emailEnabled, boolean emailAvailable, List<ChildNote> children) {}

    private record Skill(String slug, String name, int answers, double change, double theta, int correctStreak,
                         int missStreak, String mistakeTag, boolean slipped, boolean strong) {}

    private final JdbcTemplate jdbc;
    private final EmailService email;
    private final String frontendUrl;
    private final ZoneId zone;
    private final Clock clock;
    private final WeeklyNoteCopy copy = WeeklyNoteCopy.load();
    private K3TuningProperties tuning = new K3TuningProperties();

    @Autowired(required = false)
    public void setTuning(K3TuningProperties tuning) {
        this.tuning = tuning;
    }

    @Autowired
    public WeeklyNoteService(JdbcTemplate jdbc, EmailService email,
                             @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}") String frontendUrl,
                             @Value("${app.weekly-note.zone:${WEEKLY_NOTE_ZONE:Asia/Kolkata}}") String zone) {
        this(jdbc, email, frontendUrl, ZoneId.of(zone), Clock.systemUTC());
    }

    WeeklyNoteService(JdbcTemplate jdbc, EmailService email, String frontendUrl, ZoneId zone, Clock clock) {
        this.jdbc = jdbc;
        this.email = email;
        this.frontendUrl = frontendUrl == null || frontendUrl.isBlank()
                ? "http://localhost:3000" : frontendUrl.trim().replaceAll("/+$", "");
        this.zone = zone;
        this.clock = clock;
    }

    /** Today and the six days before it, as shown on the Progress page. */
    @Transactional(readOnly = true)
    public NoteView view(User parent) {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
        return new NoteView(isEnabled(parent.getId()), email.canDeliver(),
                notesFor(parent.getId(), now.toLocalDate().minusDays(6).atStartOfDay(zone), now));
    }

    @Transactional
    public void setEnabled(User parent, boolean enabled) {
        jdbc.update("INSERT INTO parent_weekly_note_settings (parent_id, enabled, stop_token) VALUES (?, ?, ?) "
                        + "ON CONFLICT (parent_id) DO UPDATE SET enabled = EXCLUDED.enabled, updated_at = NOW()",
                parent.getId(), enabled, UUID.randomUUID().toString());
    }

    /** From the link in the email, without signing in. Says nothing about whether the link was known. */
    @Transactional
    public void stop(String token) {
        if (token == null || token.isBlank() || token.length() > 64) return;
        jdbc.update("UPDATE parent_weekly_note_settings SET enabled = FALSE, updated_at = NOW() WHERE stop_token = ?", token);
    }

    @Scheduled(cron = "0 5 * * * *")
    public void sendDueNotes() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
        LocalDate weekStart = dueWeek(now);
        if (weekStart == null || !email.canDeliver()) return;
        List<Map<String, Object>> parents = jdbc.queryForList(
                "SELECT u.id, u.name, u.email, s.stop_token FROM parent_weekly_note_settings s JOIN users u ON u.id = s.parent_id "
                        + "WHERE s.enabled AND u.role = 'parent' AND u.account_status = 'active' AND NOT u.is_deleted "
                        + "AND LOWER(u.email) <> ? "
                        + "AND EXISTS (SELECT 1 FROM parental_consents c WHERE c.parent_id = u.id AND c.status = 'GRANTED' AND c.policy_version = ?) "
                        + "AND NOT EXISTS (SELECT 1 FROM parent_weekly_notes n WHERE n.parent_id = u.id AND n.week_start = ?) ORDER BY u.id",
                DemoFamilyService.EMAIL, ParentalConsentService.POLICY_VERSION, Date.valueOf(weekStart));
        for (Map<String, Object> parent : parents) {
            try {
                send(parent, weekStart);
            } catch (RuntimeException e) {
                log.error("The weekly note for parent {} failed: {}", parent.get("id"), e.getMessage());
            }
        }
    }

    private void send(Map<String, Object> parent, LocalDate weekStart) {
        Integer parentId = (Integer) parent.get("id");
        List<ChildNote> notes = notesFor(parentId, weekStart.atStartOfDay(zone), weekStart.plusWeeks(1).atStartOfDay(zone));
        if (notes.isEmpty()) return; // A quiet week gets no email: a reminder would only feel like nagging.

        // Claimed before sending, so two servers or a restart can never email the same week twice.
        if (jdbc.update("INSERT INTO parent_weekly_notes (parent_id, week_start) VALUES (?, ?) ON CONFLICT DO NOTHING",
                parentId, Date.valueOf(weekStart)) == 0) return;

        List<String> paragraphs = new ArrayList<>();
        notes.forEach(note -> paragraphs.addAll(note.lines()));
        // The subject shows on lock screens, so it never names a child.
        boolean sent = email.trySendParentEmail((String) parent.get("email"), (String) parent.get("name"),
                "Your MySlate note for this week", "This week on MySlate", paragraphs,
                "See their progress", frontendUrl + "/parent",
                "Stop these weekly notes", frontendUrl + "/weekly-note/stop?token=" + parent.get("stop_token"));
        if (!sent) {
            jdbc.update("DELETE FROM parent_weekly_notes WHERE parent_id = ? AND week_start = ?", parentId, Date.valueOf(weekStart));
        }
    }

    /** The Monday of the week to report on, or null when it isn't time: Sunday 5 pm to Tuesday 8 pm, daytime only. */
    static LocalDate dueWeek(ZonedDateTime now) {
        DayOfWeek day = now.getDayOfWeek();
        int hour = now.getHour();
        boolean due = switch (day) {
            case SUNDAY -> hour >= 17 && hour < 21;
            case MONDAY, TUESDAY -> hour >= 8 && hour < 20;
            default -> false;
        };
        if (!due) return null;
        LocalDate monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return day == DayOfWeek.SUNDAY ? monday : monday.minusWeeks(1);
    }

    private boolean isEnabled(Integer parentId) {
        return jdbc.queryForList("SELECT enabled FROM parent_weekly_note_settings WHERE parent_id = ?", Boolean.class, parentId)
                .contains(Boolean.TRUE);
    }

    private List<ChildNote> notesFor(Integer parentId, ZonedDateTime from, ZonedDateTime to) {
        Timestamp since = Timestamp.from(from.toInstant());
        Timestamp until = Timestamp.from(to.toInstant());
        List<ChildNote> notes = new ArrayList<>();
        jdbc.queryForList("SELECT id, nickname FROM child_profiles WHERE parent_id = ? AND is_active ORDER BY id", parentId)
                .forEach(child -> {
                    Integer id = (Integer) child.get("id");
                    String nickname = (String) child.get("nickname");
                    List<String> lines = linesFor(id, nickname, since, until);
                    if (!lines.isEmpty()) notes.add(new ChildNote(id, nickname, lines));
                });
        return notes;
    }

    private List<String> linesFor(Integer childId, String nickname, Timestamp since, Timestamp until) {
        List<Skill> skills = jdbc.query(
                "SELECT s.slug, s.name, COUNT(*) AS answers, SUM(p.delta_theta) AS change, m.theta, m.consecutive_correct, "
                        + "m.consecutive_misses, m.last_misconception_tag, BOOL_OR(p.delta_theta < 0), k.age_band, s.band FROM mastery_snapshots p "
                        + "JOIN child_profiles k ON k.id = p.child_profile_id "
                        + "JOIN subtopics s ON s.id = p.subtopic_id "
                        + "JOIN student_subtopic_mastery m ON m.subtopic_id = p.subtopic_id AND m.child_profile_id = p.child_profile_id "
                        + "WHERE p.child_profile_id = ? AND p.created_at >= ? AND p.created_at <= ? GROUP BY s.id, m.id, k.id ORDER BY s.id",
                (rs, i) -> new Skill(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getDouble(4), rs.getDouble(5),
                        rs.getInt(6), rs.getInt(7), rs.getString(8), rs.getBoolean(9),
                        rs.getDouble(5) >= tuning.strongTheta(rs.getString(10), rs.getString(11))), childId, since, until);
        if (skills.isEmpty()) return List.of();
        long days = jdbc.queryForList("SELECT DISTINCT date_trunc('minute', created_at) FROM mastery_snapshots "
                        + "WHERE child_profile_id = ? AND created_at >= ? AND created_at <= ?", Timestamp.class, childId, since, until)
                .stream().map(t -> t.toInstant().atZone(zone).toLocalDate()).distinct().count();
        List<String> lines = compose(nickname, days, skills);
        String example = commonestMistake(childId, since, until);
        if (example != null) lines.add(Math.min(lines.size(), 3), "The slip we saw most: " + example);
        return lines;
    }

    /** What happened, in one real answer, for the mistake made most often. Null unless it happened more than once. */
    private String commonestMistake(Integer childId, Timestamp since, Timestamp until) {
        return jdbc.query("SELECT q.misconception_tag, (ARRAY_AGG(q.diagnosed_reason ORDER BY q.answered_at DESC))[1] "
                        + "FROM adaptive_served_questions q JOIN adaptive_quiz_sessions s ON s.id = q.session_id "
                        + "WHERE s.child_profile_id = ? AND q.answered_at >= ? AND q.answered_at <= ? AND q.diagnosed_reason <> '' "
                        + "GROUP BY q.misconception_tag HAVING COUNT(*) >= ? ORDER BY COUNT(*) DESC, q.misconception_tag",
                (rs, i) -> copy.mistake(rs.getString(1)) == null ? null // Not one of our own rules, so nobody has checked the wording.
                        : AiGuardrailService.parentSafeText(rs.getString(2)), childId, since, until, MIN_REPEATS_FOR_EXAMPLE)
                .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    private List<String> compose(String nickname, long days, List<Skill> skills) {
        List<String> lines = new ArrayList<>();
        lines.add("%s practised on %s this week.".formatted(nickname, days == 1 ? "one day" : days + " days"));

        // The best story is a mistake made this week and then put right.
        Skill fixed = skills.stream().filter(s -> s.slipped() && copy.mistake(s.mistakeTag()) != null && s.correctStreak() >= GOT_IT_STREAK)
                .max(java.util.Comparator.comparingInt(Skill::correctStreak)).orElse(null);
        Skill improved = skills.stream().filter(s -> s != fixed && s.answers() >= MIN_ANSWERS_FOR_PROGRESS && s.change() > 0)
                .max(java.util.Comparator.comparingDouble(Skill::change)).orElse(null);
        Skill tricky = skills.stream().filter(s -> s != fixed && s != improved && s.missStreak() > 0)
                .max(java.util.Comparator.comparingInt(Skill::missStreak)).orElse(null);

        if (fixed != null) {
            lines.add("%s had been %s, and has now got the last %d right."
                    .formatted(nickname, copy.mistake(fixed.mistakeTag()), fixed.correctStreak()));
        }
        if (improved != null) {
            lines.add((improved.strong() ? "%s now looks confident with %s." : "%s is getting the hang of %s.")
                    .formatted(nickname, nameOf(improved)));
        }
        if (tricky != null) {
            String mistake = copy.mistake(tricky.mistakeTag());
            lines.add(mistake == null
                    ? "Still tricky: %s. That’s what we’ll practise next.".formatted(nameOf(tricky))
                    : "Still tricky: %s has been %s. That’s what we’ll practise next.".formatted(nickname, mistake));
        }

        Skill focus = tricky != null ? tricky : fixed != null ? fixed : improved != null ? improved : skills.get(0);
        WeeklyNoteCopy.SkillCopy skillCopy = copy.skills().get(focus.slug());
        if (skillCopy != null) lines.add("Try this at home: " + skillCopy.tryIt());
        return lines;
    }

    private String nameOf(Skill skill) {
        WeeklyNoteCopy.SkillCopy skillCopy = copy.skills().get(skill.slug());
        return skillCopy != null ? skillCopy.name() : skill.name();
    }
}
