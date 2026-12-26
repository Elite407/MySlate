package com.olp.controller;

import com.olp.dto.AuthResponse;
import com.olp.dto.RegisterRequest;
import com.olp.dto.ResetPasswordWithOtpRequest;
import com.olp.dto.SendOtpRequest;
import com.olp.dto.SendOtpResponse;
import com.olp.dto.UserResponse;
import com.olp.exception.OtpInvalidException;
import com.olp.service.OtpAuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpAuthControllerTest {

    @Mock
    private OtpAuthService otpAuthService;

    @InjectMocks
    private OtpAuthController otpAuthController;

    @Test
    void testSendPasswordResetOtp_PassesEmailToService() {
        SendOtpRequest request = new SendOtpRequest("sam@example.com");
        SendOtpResponse expected = new SendOtpResponse("Reset code sent", "sa***@example.com");
        when(otpAuthService.sendPasswordResetOtp("sam@example.com")).thenReturn(expected);

        ResponseEntity<SendOtpResponse> response = otpAuthController.sendPasswordResetOtp(request);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("sa***@example.com", Objects.requireNonNull(response.getBody()).getMaskedEmail());
    }

    @Test
    void testResetPasswordWithOtp_Returns200WithSuccessMessage() {
        ResetPasswordWithOtpRequest request =
                new ResetPasswordWithOtpRequest("sam@example.com", "123456", "newpass1", "newpass1");

        ResponseEntity<Map<String, String>> response = otpAuthController.resetPasswordWithOtp(request);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("Password has been successfully reset. You may now log in with your new password.",
                Objects.requireNonNull(response.getBody()).get("message"));
        verify(otpAuthService, times(1)).resetPasswordWithOtp(request);
    }

    @Test
    void testResetPasswordWithOtp_ServiceFailurePropagates() {
        ResetPasswordWithOtpRequest request =
                new ResetPasswordWithOtpRequest("sam@example.com", "123456", "newpass1", "different");
        doThrow(new IllegalArgumentException("New password and confirmation password do not match."))
                .when(otpAuthService).resetPasswordWithOtp(request);

        assertThrows(IllegalArgumentException.class, () -> otpAuthController.resetPasswordWithOtp(request));
    }
}
