package com.olp.security;

import com.olp.dto.LoginRequest;
import com.olp.entity.User;
import com.olp.exception.InvalidCredentialsException;
import com.olp.exception.TooManyOtpAttemptsException;
import com.olp.repository.UserRepository;
import com.olp.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AttemptLimiterTest {

    private static final AttemptLimiter.Rule RULE = new AttemptLimiter.Rule("test:", 3, 60_000L);

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final AttemptLimiter limiter = new AttemptLimiter(null, now::get);
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private AuthService auth;

    @BeforeEach
    void setUp() {
        auth = new AuthService(users, passwords, mock(JwtUtil.class));
        auth.setAttemptLimiter(limiter);
    }

    @Test
    void aBurstAcrossTheEdgeOfAMinuteDoesNotGetDoubleTheLimit() {
        now.addAndGet(59_000);
        for (int i = 0; i < 3; i++) assertTrue(limiter.allow(RULE, "a"));
        now.addAndGet(2_000);
        assertFalse(limiter.allow(RULE, "a"), "still the same three attempts within a minute");
        assertTrue(limiter.allow(RULE, "b"), "someone else is not affected");
        now.addAndGet(58_000);
        assertTrue(limiter.allow(RULE, "a"), "a refused attempt must not extend the wait");
    }

    @Test
    void oneAccountIsLimitedEvenWhenTheCorrectPasswordComesLater() {
        User parent = new User("Pat", "pat@example.com", "hash", "parent", "active");
        when(users.findByEmail("pat@example.com")).thenReturn(Optional.of(parent));
        for (int i = 0; i < 10; i++) {
            assertThrows(InvalidCredentialsException.class, () -> auth.login(login(" PAT@example.com ")));
        }
        when(passwords.matches(any(), any())).thenReturn(true);
        assertThrows(TooManyOtpAttemptsException.class, () -> auth.login(login("pat@example.com")));
        now.addAndGet(600_000);
        assertDoesNotThrow(() -> auth.login(login("pat@example.com")));
    }

    @Test
    void anUnknownAddressIsLimitedInTheSameWay() {
        when(users.findByEmail(any())).thenReturn(Optional.empty());
        for (int i = 0; i < 10; i++) {
            assertThrows(InvalidCredentialsException.class, () -> auth.login(login("nobody@example.com")));
        }
        assertThrows(TooManyOtpAttemptsException.class, () -> auth.login(login("nobody@example.com")));
    }

    @Test
    void aCorrectPasswordClearsEarlierMistakes() {
        User parent = new User("Pat", "pat@example.com", "hash", "parent", "active");
        when(users.findByEmail("pat@example.com")).thenReturn(Optional.of(parent));
        for (int round = 0; round < 3; round++) {
            when(passwords.matches(any(), any())).thenReturn(false);
            for (int i = 0; i < 9; i++) {
                assertThrows(InvalidCredentialsException.class, () -> auth.login(login("pat@example.com")));
            }
            when(passwords.matches(any(), any())).thenReturn(true);
            assertDoesNotThrow(() -> auth.login(login("pat@example.com")));
        }
    }

    private static LoginRequest login(String email) {
        LoginRequest request = new LoginRequest();
        request.setEmail(email);
        request.setPassword("whatever");
        return request;
    }
}
