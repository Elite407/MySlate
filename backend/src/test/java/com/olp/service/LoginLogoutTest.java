package com.olp.service;

import com.olp.dto.LoginRequest;
import com.olp.entity.User;
import com.olp.exception.AccountStatusException;
import com.olp.exception.InvalidCredentialsException;
import com.olp.repository.UserRepository;
import com.olp.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LoginLogoutTest {

    @Mock
    private UserRepository userRepository;


    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtUtil jwtUtil;

    private TokenBlacklistService tokenBlacklistService;
    private AuthService authService;

    private User activeParent;
    private User pendingParent;
    private User suspendedUser;

    @BeforeEach
    void setUp() {
        tokenBlacklistService = new TokenBlacklistService();
        authService = new AuthService(
                userRepository,
                passwordEncoder,
                jwtUtil,
                tokenBlacklistService
        );

        activeParent = new User("Dr. Jane", "jane@olp.com", "$2a$10$hashedPasswordJane", "parent", "active");
        activeParent.setId(10);

        pendingParent = new User("Dr. Smith", "smith@olp.com", "$2a$10$hashedPasswordSmith", "parent", "pending");
        pendingParent.setId(20);

        suspendedUser = new User("Bad User", "bad@olp.com", "$2a$10$hashedPasswordBad", "student", "suspended");
        suspendedUser.setId(30);
    }

    // =========================================================================
    // 1. LOGIN TESTS
    // =========================================================================

    @Test
    void testLogin_ActiveParent_Success_PasswordsVerifiedWithBCrypt() {
        LoginRequest request = new LoginRequest("jane@olp.com", "SecretPass123!");
        when(userRepository.findByEmail("jane@olp.com")).thenReturn(Optional.of(activeParent));
        when(passwordEncoder.matches("SecretPass123!", "$2a$10$hashedPasswordJane")).thenReturn(true);
        when(jwtUtil.generateToken(10, "parent")).thenReturn("jwt.token.parent");

        var response = authService.login(request);

        assertNotNull(response);
        assertEquals("jwt.token.parent", response.getToken());
        assertEquals("jane@olp.com", response.getUser().getEmail());
        assertEquals("parent", response.getUser().getRole());
        verify(passwordEncoder).matches("SecretPass123!", "$2a$10$hashedPasswordJane");
    }

    @Test
    void testLogin_InvalidPassword_ThrowsInvalidCredentials() {
        LoginRequest request = new LoginRequest("jane@olp.com", "WrongPassword");
        when(userRepository.findByEmail("jane@olp.com")).thenReturn(Optional.of(activeParent));
        when(passwordEncoder.matches("WrongPassword", "$2a$10$hashedPasswordJane")).thenReturn(false);

        assertThrows(InvalidCredentialsException.class, () -> authService.login(request));
    }

    @Test
    void testLogin_PendingAccount_ThrowsAccountStatusException() {
        LoginRequest request = new LoginRequest("smith@olp.com", "SecretPass123!");
        when(userRepository.findByEmail("smith@olp.com")).thenReturn(Optional.of(pendingParent));
        when(passwordEncoder.matches("SecretPass123!", "$2a$10$hashedPasswordSmith")).thenReturn(true);

        AccountStatusException ex = assertThrows(AccountStatusException.class, () -> authService.login(request));
        assertTrue(ex.getMessage().contains("not active yet"));
    }

    @Test
    void testLogin_SuspendedUser_ThrowsAccountStatusException() {
        LoginRequest request = new LoginRequest("bad@olp.com", "SecretPass123!");
        when(userRepository.findByEmail("bad@olp.com")).thenReturn(Optional.of(suspendedUser));
        when(passwordEncoder.matches("SecretPass123!", "$2a$10$hashedPasswordBad")).thenReturn(true);

        AccountStatusException ex = assertThrows(AccountStatusException.class, () -> authService.login(request));
        assertTrue(ex.getMessage().toLowerCase().contains("suspended"));
    }

    // =========================================================================
    // 2. LOGOUT & TOKEN BLACKLISTING TESTS
    // =========================================================================

    @Test
    void testLogout_BlacklistsTokenAndClearsSession() {
        String token = "valid.jwt.token.to.blacklist";
        assertFalse(tokenBlacklistService.isTokenBlacklisted(token));

        authService.logout(token);

        assertTrue(tokenBlacklistService.isTokenBlacklisted(token));
    }

    @Test
    void testLogout_FromHttpServletRequest_ExtractsBearerToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token123");

        authService.logout(request);

        assertTrue(tokenBlacklistService.isTokenBlacklisted("token123"));
    }

    @Test
    void anUnknownAddressIsCheckedAgainstAPasswordToo() {
        when(userRepository.findByEmail("nobody@olp.com")).thenReturn(Optional.empty());
        LoginRequest request = new LoginRequest();
        request.setEmail("nobody@olp.com");
        request.setPassword("whatever-1");
        assertThrows(InvalidCredentialsException.class, () -> authService.login(request));
        verify(passwordEncoder).matches(eq("whatever-1"), any());
    }
}
