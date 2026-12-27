package com.olp.service;

import com.olp.exception.MailDeliveryException;
import com.olp.security.JwtUtil;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.ServletWebRequest;

import javax.sql.DataSource;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * What a password reset holds while its email is being sent. Every call runs as a web request does, with
 * open-in-view on. Commits real rows, so it removes them afterwards.
 */
@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=none"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
@Import(OtpAuthService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PasswordResetConnectionPostgresIntegrationTest {

    private static final String EMAIL = "reset-connection@example.com";

    @Autowired private OtpAuthService otp;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private EntityManagerFactory emf;
    @MockBean private EmailService emailService;
    @MockBean private PasswordEncoder passwordEncoder;
    @MockBean private JwtUtil jwtUtil;
    @MockBean private TokenBlacklistService tokenBlacklistService;

    @BeforeEach
    void addParent() {
        jdbc.update("INSERT INTO users (name, email, password_hash, role, account_status) VALUES ('Pat', ?, 'x', 'parent', 'active')", EMAIL);
        when(emailService.canDeliver()).thenReturn(true);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM two_factor_tokens WHERE user_id = (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    @Test
    void noTransactionOrConnectionIsHeldWhileTheEmailIsSent() {
        AtomicBoolean transactionOpen = new AtomicBoolean(true);
        AtomicInteger connectionsInUse = new AtomicInteger(-1);
        whileSending(() -> {
            transactionOpen.set(TransactionSynchronizationManager.isActualTransactionActive());
            connectionsInUse.set(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections());
        });

        requestReset();

        assertFalse(transactionOpen.get());
        assertEquals(0, connectionsInUse.get());
        assertEquals(1, usableCodes());
    }

    @Test
    void aCodeThatWasNotSentIsDroppedSoTheParentCanAskAgainStraightAway() {
        whileSending(() -> {
            throw new MailDeliveryException("The provider did not answer", false);
        });
        assertThrows(MailDeliveryException.class, this::requestReset);
        assertEquals(0, usableCodes());

        whileSending(() -> { });
        requestReset();

        assertEquals(1, usableCodes());
        verify(emailService, times(2)).sendOtpEmail(eq(EMAIL), eq("Pat"), any(), any(), anyInt());
    }

    private void whileSending(Runnable meanwhile) {
        doAnswer(call -> {
            meanwhile.run();
            return null;
        }).when(emailService).sendOtpEmail(any(), any(), any(), any(), anyInt());
    }

    private int usableCodes() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM two_factor_tokens t JOIN users u ON u.id = t.user_id "
                + "WHERE u.email = ? AND NOT t.is_used", Integer.class, EMAIL);
    }

    private void requestReset() {
        OpenEntityManagerInViewInterceptor openInView = new OpenEntityManagerInViewInterceptor();
        openInView.setEntityManagerFactory(emf);
        ServletWebRequest web = new ServletWebRequest(new MockHttpServletRequest());
        openInView.preHandle(web);
        try {
            otp.sendPasswordResetOtp(EMAIL);
        } finally {
            openInView.afterCompletion(web, null);
        }
    }
}
