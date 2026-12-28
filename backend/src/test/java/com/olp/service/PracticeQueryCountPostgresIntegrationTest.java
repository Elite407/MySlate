package com.olp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.config.K3TuningProperties;
import com.olp.controller.ParentDashboardController;
import com.olp.controller.SlateCourseController;
import com.olp.controller.SlateReadingController;
import com.olp.controller.SlateWritingController;
import com.olp.dto.AdaptiveAnswerRequest;
import com.olp.dto.AdaptiveNextQuestionResponse;
import com.olp.entity.ChildProfile;
import com.olp.entity.User;
import com.olp.security.ChildPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A child waits on these calls, and in production every query is a network round trip. The limits keep the
 * number of queries independent of how many questions or skills a course has. Rolled back after each test.
 */
@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.generate_statistics=true"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
@Import({AdaptiveQuizService.class, MasteryService.class, AutoGradingService.class, AiGuardrailService.class,
        K3TuningProperties.class, ObjectMapper.class, SlateReadingController.class, SlateWritingController.class,
        SlateCourseController.class, ParentDashboardController.class, ParentDashboardService.class})
class PracticeQueryCountPostgresIntegrationTest {

    @Autowired private AdaptiveQuizService quiz;
    @Autowired private SlateReadingController reading;
    @Autowired private SlateWritingController writing;
    @Autowired private SlateCourseController courses;
    @Autowired private ParentDashboardController dashboard;
    @Autowired private EntityManager em;
    @Autowired private EntityManagerFactory emf;
    @MockBean private ChildSafetyService childSafetyService;

    private User parent;
    private ChildPrincipal learner;
    private Integer mathsCourseId;

    @BeforeEach
    void newChild() {
        parent = new User("Pat", "query-count@example.com", "hash", "parent", "active");
        em.persist(parent);
        ChildProfile child = new ChildProfile();
        child.setParent(parent);
        child.setNickname("Bo");
        child.setAgeBand("6-7");
        em.persist(child);
        learner = new ChildPrincipal(child.getId(), parent.getId(), "6-7");
        mathsCourseId = (Integer) em.createNativeQuery("SELECT id FROM courses WHERE title = 'K-3 Arithmetic Foundations'")
                .getSingleResult();
    }

    /** Runs the call the way a new request would: nothing cached from earlier work. */
    private <T> T limited(String name, int maxQueries, Supplier<T> call) {
        em.flush();
        em.clear();
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        T result = call.get();
        em.flush();
        long queries = stats.getPrepareStatementCount();
        System.out.println("[query-count] " + name + " = " + queries);
        assertTrue(queries <= maxQueries, name + " ran " + queries + " queries, limit " + maxQueries);
        return result;
    }

    @Test
    void practiceSessionStaysWithinItsQueryBudget() {
        // The first visit also creates one mastery row per skill.
        limited("first start", 18, () -> quiz.startChildSession(learner, mathsCourseId, 5));
        Integer sessionId = limited("later start", 6, () -> quiz.startChildSession(learner, mathsCourseId, 5)).getSessionId();

        AdaptiveNextQuestionResponse first = limited("first question", 8, () -> quiz.getNextQuestionForChild(learner, sessionId));
        AdaptiveAnswerRequest answer = new AdaptiveAnswerRequest();
        answer.setQuestionId(first.getQuestionId());
        answer.setSubmittedAnswer("1");
        answer.setResponseSeconds(9);
        limited("answer", 16, () -> quiz.submitAnswerForChild(learner, sessionId, answer));
        limited("next question", 8, () -> quiz.getNextQuestionForChild(learner, sessionId));
    }

    @Test
    void studioPromptsStayWithinTheirQueryBudget() {
        assertFalse(limited("reading prompts", 7, () -> reading.listPrompts(learner)).isEmpty());
        assertFalse(limited("writing prompts", 7, () -> writing.listPrompts(learner)).isEmpty());
    }

    @Test
    void progressAndCourseListsStayWithinTheirQueryBudget() {
        assertFalse(limited("course list", 2, () -> courses.listCourses(learner)).isEmpty());
        assertFalse(limited("parent progress", 6,
                () -> dashboard.getChildMastery(parent, learner.childProfileId(), null)).courses().isEmpty());
    }
}
