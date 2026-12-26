package com.olp.security;

import com.olp.controller.AuthController;
import com.olp.dto.ApiResponse;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.User;
import com.olp.exception.GlobalExceptionHandler;
import com.olp.exception.OtpExpiredException;
import com.olp.exception.OtpInvalidException;
import com.olp.exception.TooManyOtpAttemptsException;
import com.olp.repository.*;
import com.olp.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Phase1SecurityRegressionTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void globalExceptionHandler_mapsOtpAndConflictExceptionsWithout500() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        assertEquals(400, handler.handleOtpBadRequest(new OtpInvalidException("bad otp")).getStatusCode().value());
        assertEquals(400, handler.handleOtpBadRequest(new OtpExpiredException("expired otp")).getStatusCode().value());
        assertEquals(429, handler.handleTooManyOtpAttempts(new TooManyOtpAttemptsException("too many")).getStatusCode().value());
        assertEquals(409, handler.handleDataIntegrity(new DataIntegrityViolationException("dup")).getStatusCode().value());
        assertEquals(405, handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("GET")).getStatusCode().value());
    }

    @Test
    void authController_redirectsPasswordResetGetToFrontend() {
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService);
        ReflectionTestUtils.setField(controller, "frontendUrl", "http://localhost:3000/");

        ResponseEntity<Void> redirect = controller.openPasswordResetForm("tok+1");
        assertEquals(HttpStatus.FOUND, redirect.getStatusCode());
        assertEquals("http://localhost:3000/#reset-password?token=tok%2B1",
                Objects.requireNonNull(redirect.getHeaders().getLocation()).toString());

        when(authService.verifyEmail("vtok")).thenReturn(new ApiResponse(true, "Verified"));
        ResponseEntity<Void> verifyRedirect = controller.verifyEmailFromBrowser("vtok");
        assertEquals(HttpStatus.FOUND, verifyRedirect.getStatusCode());
        assertTrue(Objects.requireNonNull(verifyRedirect.getHeaders().getLocation()).toString().contains("#verify-email?verified=1"));
    }
}
