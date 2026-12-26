package com.olp.entity;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** A new alert asks for an email, and saving the alert later never undoes what the email sender recorded. */
@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
class ChildSafetyEventPostgresIntegrationTest {

    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void emailStatusIsSetOnceAndThenBelongsToTheSender() {
        User parent = new User("Pat", "safety-entity@example.com", "hash", "parent", "active");
        em.persist(parent);
        ChildProfile child = new ChildProfile();
        child.setParent(parent);
        child.setNickname("Bo");
        child.setAgeBand("6-7");
        em.persist(child);
        ChildSafetyEvent distress = new ChildSafetyEvent(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS, null);
        ChildSafetyEvent trick = new ChildSafetyEvent(child, null, ChildSafetyEvent.CATEGORY_PROMPT_INJECTION, null);
        em.persist(distress);
        em.persist(trick);
        em.flush();
        assertEquals("PENDING", status(distress));
        assertNull(status(trick));

        jdbc.update("UPDATE child_safety_events SET email_status = 'SENT' WHERE id = ?", distress.getId());
        distress.setAcknowledgedAt(LocalDateTime.now());
        em.flush();
        assertEquals("SENT", status(distress));
    }

    private String status(ChildSafetyEvent event) {
        return jdbc.queryForObject("SELECT email_status FROM child_safety_events WHERE id = ?", String.class, event.getId());
    }
}
