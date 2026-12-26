package com.olp.service;

import com.olp.entity.ChildSafetyEvent;
import com.olp.event.ChildSafetyRecordedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Emails the parent when a safety alert is recorded, so a distressed child does not wait for the next time
 * someone opens the dashboard. The email never quotes the child or includes their nickname.
 */
@Component
public class ChildSafetyAlertEmailListener {

    private static final Logger log = LoggerFactory.getLogger(ChildSafetyAlertEmailListener.class);
    private static final long REPEAT_AFTER_MS = 10 * 60_000L;

    private final JdbcTemplate jdbc;
    private final EmailService email;
    private final String frontendUrl;
    private final Map<String, Long> lastSent = new ConcurrentHashMap<>();

    public ChildSafetyAlertEmailListener(JdbcTemplate jdbc, EmailService email,
                                         @Value("${app.frontend-url:${FRONTEND_URL:http://localhost:3000}}") String frontendUrl) {
        this.jdbc = jdbc;
        this.email = email;
        this.frontendUrl = frontendUrl == null ? "" : frontendUrl.trim().replaceAll("/+$", "");
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSafetyEvent(ChildSafetyRecordedEvent event) {
        // Typing instructions at the tutor is worth showing on the dashboard, not an email.
        if (ChildSafetyEvent.CATEGORY_PROMPT_INJECTION.equals(event.category())) return;
        if (!email.canDeliver()) {
            log.warn("Safety alert for child profile {} was not emailed: email is not configured", event.childProfileId());
            return;
        }
        long now = System.currentTimeMillis();
        lastSent.values().removeIf(sent -> now - sent >= REPEAT_AFTER_MS);
        String key = event.childProfileId() + ":" + event.category();
        if (lastSent.putIfAbsent(key, now) != null) return;

        List<Map<String, Object>> parent = jdbc.queryForList(
                "SELECT u.email, u.name FROM child_profiles c JOIN users u ON u.id = c.parent_id WHERE c.id = ?",
                event.childProfileId());
        // The demo family's address isn't a real mailbox; bounces would hurt delivery to real parents.
        if (parent.isEmpty() || DemoFamilyService.EMAIL.equalsIgnoreCase((String) parent.get(0).get("email"))) return;
        boolean urgent = ChildSafetyEvent.CATEGORY_CHILD_DISTRESS.equals(event.category());
        boolean sent = email.trySendParentEmail((String) parent.get(0).get("email"), (String) parent.get(0).get("name"),
                urgent ? "Please check in with your child" : "A note about your child’s MySlate practice",
                urgent ? "Please check in with your child" : "Something to talk about together",
                List.of(ChildSafetyService.guidanceFor(event.category())),
                "Open safety alerts", frontendUrl + "/parent");
        if (!sent) lastSent.remove(key);
    }
}
