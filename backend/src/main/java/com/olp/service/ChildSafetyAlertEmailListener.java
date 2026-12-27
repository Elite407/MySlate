package com.olp.service;

import com.olp.entity.ChildSafetyEvent;
import com.olp.event.ChildSafetyRecordedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Emails the parent when a safety alert is recorded, so a distressed child does not wait for the next time
 * someone opens the dashboard. The email never quotes the child or includes their nickname.
 *
 * <p>The alert row itself remembers whether the email has gone. Each try first claims the row in the database,
 * so two servers never send the same one, and a failed or interrupted try is made again later.</p>
 */
@Component
public class ChildSafetyAlertEmailListener {

    private static final Logger log = LoggerFactory.getLogger(ChildSafetyAlertEmailListener.class);

    /** Minutes to wait after each try. When they run out, the alert is only on the dashboard. */
    private static final int[] RETRY_MINUTES = {2, 5, 15, 30, 60, 120, 240, 240};

    private final JdbcTemplate jdbc;
    private final EmailService email;
    private final TransactionTemplate transactions;
    private final TaskScheduler scheduler;
    private final String frontendUrl;

    private record Claim(String address, String name, String category, int attempt) {}

    public ChildSafetyAlertEmailListener(JdbcTemplate jdbc, EmailService email, PlatformTransactionManager transactions,
                                         TaskScheduler scheduler,
                                         @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}") String frontendUrl) {
        this.jdbc = jdbc;
        this.email = email;
        this.transactions = new TransactionTemplate(transactions);
        this.scheduler = scheduler;
        this.frontendUrl = frontendUrl == null ? "" : frontendUrl.trim().replaceAll("/+$", "");
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSafetyEvent(ChildSafetyRecordedEvent event) {
        deliver(event.eventId());
    }

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        deliverDue();
    }

    /** Retries normally run on their own timer. This finds any whose timer was lost in a restart. */
    @Scheduled(cron = "0 20 * * * *")
    public void deliverDue() {
        jdbc.queryForList("SELECT id FROM child_safety_events WHERE email_status = 'PENDING' AND email_next_at <= clock_timestamp() ORDER BY id",
                Integer.class).forEach(this::deliver);
    }

    private void deliver(Integer eventId) {
        if (!email.canDeliver()) {
            log.warn("Safety alert {} was not emailed: email is not configured", eventId);
            return;
        }
        Claim claim = transactions.execute(status -> claim(eventId));
        if (claim == null) return;

        boolean urgent = ChildSafetyEvent.CATEGORY_CHILD_DISTRESS.equals(claim.category());
        boolean sent = email.trySendParentEmail(claim.address(), claim.name(),
                urgent ? "Please check in with your child" : "A note about your child’s MySlate practice",
                urgent ? "Please check in with your child" : "Something to talk about together",
                List.of(ChildSafetyService.guidanceFor(claim.category())),
                "Open safety alerts", frontendUrl + "/parent");
        if (sent) {
            finish(eventId, "SENT");
        } else if (claim.attempt() >= RETRY_MINUTES.length) {
            giveUp(eventId);
        } else {
            scheduler.schedule(() -> deliver(eventId),
                    Instant.now().plus(Duration.ofMinutes(RETRY_MINUTES[claim.attempt() - 1])).plusSeconds(1));
        }
    }

    /** Decides, under a lock on the child, whether this alert should be emailed now. */
    private Claim claim(Integer eventId) {
        jdbc.queryForList("SELECT c.id FROM child_profiles c JOIN child_safety_events e ON e.child_profile_id = c.id "
                + "WHERE e.id = ? FOR NO KEY UPDATE OF c", eventId);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT e.category, e.email_attempts, u.email, u.name, e.acknowledged_at IS NOT NULL AS seen, "
                        + "e.created_at < clock_timestamp() - INTERVAL '1 day' AS too_old, "
                        // Already told about the same thing within ten minutes.
                        + "EXISTS (SELECT 1 FROM child_safety_events o WHERE o.child_profile_id = e.child_profile_id AND o.category = e.category "
                        + "  AND o.id <> e.id AND o.email_status = 'SENT' AND o.created_at BETWEEN e.created_at - INTERVAL '10 minutes' AND e.created_at + INTERVAL '10 minutes') AS repeated, "
                        // Another server or thread is emailing about the same thing right now.
                        + "EXISTS (SELECT 1 FROM child_safety_events o WHERE o.child_profile_id = e.child_profile_id AND o.category = e.category "
                        + "  AND o.id <> e.id AND o.email_status = 'PENDING' AND o.email_attempts > 0 AND o.email_next_at > clock_timestamp()) AS in_progress "
                        + "FROM child_safety_events e JOIN child_profiles c ON c.id = e.child_profile_id JOIN users u ON u.id = c.parent_id "
                        + "WHERE e.id = ? AND e.email_status = 'PENDING' AND e.email_next_at <= clock_timestamp()", eventId);
        if (rows.isEmpty()) return null;
        Map<String, Object> row = rows.get(0);
        // The demo family's address isn't a real mailbox; bounces would hurt delivery to real parents.
        if ((Boolean) row.get("seen") || (Boolean) row.get("repeated")
                || DemoFamilyService.EMAIL.equalsIgnoreCase((String) row.get("email"))) {
            finish(eventId, "SKIPPED");
            return null;
        }
        if ((Boolean) row.get("in_progress")) return null;
        int attempt = (Integer) row.get("email_attempts") + 1;
        if ((Boolean) row.get("too_old") || attempt > RETRY_MINUTES.length) {
            giveUp(eventId);
            return null;
        }
        jdbc.update("UPDATE child_safety_events SET email_attempts = ?, email_next_at = clock_timestamp() + ? * INTERVAL '1 minute' WHERE id = ?",
                attempt, RETRY_MINUTES[attempt - 1], eventId);
        return new Claim((String) row.get("email"), (String) row.get("name"), (String) row.get("category"), attempt);
    }

    private void finish(Integer eventId, String status) {
        jdbc.update("UPDATE child_safety_events SET email_status = ? WHERE id = ?", status, eventId);
    }

    private void giveUp(Integer eventId) {
        finish(eventId, "FAILED");
        log.error("Safety alert {} could not be emailed. The parent will only see it in the dashboard", eventId);
    }
}
