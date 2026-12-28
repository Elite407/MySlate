package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.TwoFactorToken;
import com.olp.entity.User;
import com.olp.exception.*;
import com.olp.repository.TwoFactorTokenRepository;
import com.olp.repository.UserRepository;
import com.olp.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpAuthServiceTest {

        @Mock
        private TwoFactorTokenRepository tokenRepository;
        @Mock
        private UserRepository userRepository;
        @Mock
        private PasswordEncoder passwordEncoder;
        @Mock
        private JwtUtil jwtUtil;
        @Mock
        private EmailService emailService;

        @InjectMocks
        private OtpAuthService otpAuthService;

        // ---------- helpers ----------

        private User user(Integer id, String email, String role, String status) {
                User u = new User("Test User", email, "oldhash", role, status);
                u.setId(id);
                return u;
        }

        private TwoFactorToken token(User u, String code, String purpose, int attempts, boolean expired) {
                LocalDateTime now = LocalDateTime.now();
                TwoFactorToken t = new TwoFactorToken(
                                u, otpAuthService.hashOf(u, code), now.minusMinutes(5), expired ? now.minusMinutes(1) : now.plusMinutes(10),
                                purpose);
                t.setAttemptCount(attempts);
                return t;
        }

        private void assertFreshToken(TwoFactorToken t, User owner, String purpose, LocalDateTime before,
                        LocalDateTime after) {
                assertSame(owner, t.getUser());
                assertEquals(purpose, t.getPurpose());
                assertTrue(t.getOtpCode().matches("[0-9a-f]{64}"), "only a hash is stored");
                assertFalse(t.isUsed());
                assertEquals(0, t.getAttemptCount());
                assertFalse(t.getExpiresAt().isBefore(before.plusMinutes(10)));
                assertFalse(t.getExpiresAt().isAfter(after.plusMinutes(10)));
        }

        // =====================================================================
        // sendPasswordResetOtp
        // =====================================================================

        @Test
        void testSendPasswordResetOtp_InvalidDomain_ThrowsBeforeLookingUpUser() {
                IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                                () -> otpAuthService.sendPasswordResetOtp("user@localhost"));

                assertTrue(ex.getMessage().contains("Email does not exist"));
                verifyNoInteractions(userRepository, tokenRepository, emailService);
        }

        @Test
        void testSendPasswordResetOtp_UnknownEmail_ReturnsGenericReceipt() {
                when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

                when(emailService.canDeliver()).thenReturn(true);
                assertTrue(otpAuthService.sendPasswordResetOtp("ghost@example.com").getMessage().contains("If your account is eligible"));
                verifyNoInteractions(tokenRepository);
                verifyNoMoreInteractions(emailService);
        }

        @Test
        void testSendPasswordResetOtp_NoEmailService_SaysSoWithoutRevealingWhetherTheAccountExists() {
                assertThrows(MailDeliveryException.class, () -> otpAuthService.sendPasswordResetOtp("acct@example.com"));
                verifyNoInteractions(userRepository, tokenRepository);
        }

        @Test
        void testSendPasswordResetOtp_AskedAgainWithinAMinute_KeepsTheCodeAlreadySent() {
                User active = user(4, "acct@example.com", "parent", "active");
                LocalDateTime now = LocalDateTime.now();
                when(emailService.canDeliver()).thenReturn(true);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(active));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(active, "PASSWORD_RESET")).thenReturn(Optional.of(
                                new TwoFactorToken(active, "123456", now.minusSeconds(20), now.plusMinutes(9), "PASSWORD_RESET")));

                assertTrue(otpAuthService.sendPasswordResetOtp("acct@example.com").getMessage().contains("If your account is eligible"));
                verify(tokenRepository, never()).save(any());
                verify(tokenRepository, never()).invalidateAllForUserAndPurpose(any(), any());
                verifyNoMoreInteractions(emailService);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                        "pending|This account is not active yet",
                        "suspended|Your account has been suspended. Please contact support",
                        "rejected|This account is not active",
                        "SUSPENDED|Your account has been suspended. Please contact support" })
        void testSendPasswordResetOtp_BlockedStatuses_ReturnGenericReceipt(String status, String message) {
                when(userRepository.findByEmail("acct@example.com"))
                                .thenReturn(Optional.of(user(4, "acct@example.com", "parent", status)));

                when(emailService.canDeliver()).thenReturn(true);
                assertTrue(otpAuthService.sendPasswordResetOtp("acct@example.com").getMessage().contains("If your account is eligible"));
                verifyNoInteractions(tokenRepository);
                verifyNoMoreInteractions(emailService);
        }

        @Test
        void testSendPasswordResetOtp_ActiveUser_IssuesPasswordResetToken() {
                when(emailService.canDeliver()).thenReturn(true);
                User active = user(4, "acct@example.com", "student", "active");
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(active));
                LocalDateTime before = LocalDateTime.now();

                SendOtpResponse response = otpAuthService.sendPasswordResetOtp("  ACCT@example.com ");

                LocalDateTime after = LocalDateTime.now();
                verify(tokenRepository).invalidateAllForUserAndPurpose(active, "PASSWORD_RESET");
                ArgumentCaptor<TwoFactorToken> captor = ArgumentCaptor.forClass(TwoFactorToken.class);
                verify(tokenRepository).save(captor.capture());
                assertFreshToken(captor.getValue(), active, "PASSWORD_RESET", before, after);
                ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
                verify(emailService).sendOtpEmail(org.mockito.ArgumentMatchers.eq("acct@example.com"), org.mockito.ArgumentMatchers.eq("Test User"),
                                code.capture(), org.mockito.ArgumentMatchers.eq("Password Reset"), org.mockito.ArgumentMatchers.eq(10));
                assertTrue(code.getValue().matches("\\d{6}"));
                assertEquals(otpAuthService.hashOf(active, code.getValue()), captor.getValue().getOtpCode());
                assertEquals("If your account is eligible, you will receive a reset code valid for 10 minutes.",
                                response.getMessage());
                assertEquals("ac***@example.com", response.getMaskedEmail());
        }

        @Test
        void testSendPasswordResetOtp_CommitsTheCodeBeforeSendingTheEmail() {
                PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
                otpAuthService.setTransactionManager(manager);
                User active = user(4, "acct@example.com", "parent", "active");
                when(emailService.canDeliver()).thenReturn(true);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(active));

                otpAuthService.sendPasswordResetOtp("acct@example.com");

                InOrder order = inOrder(manager, tokenRepository, emailService);
                order.verify(manager).getTransaction(any());
                order.verify(tokenRepository).save(any());
                order.verify(manager).commit(any());
                order.verify(emailService).sendOtpEmail(any(), any(), any(), any(), anyInt());
                order.verifyNoMoreInteractions();
        }

        @Test
        void testSendPasswordResetOtp_WhenTheEmailFails_TheUnsentCodeDoesNotBlockAnotherTry() {
                User active = user(4, "acct@example.com", "parent", "active");
                when(emailService.canDeliver()).thenReturn(true);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(active));
                doThrow(new MailDeliveryException("down", true)).when(emailService)
                                .sendOtpEmail(any(), any(), any(), any(), anyInt());

                assertThrows(MailDeliveryException.class, () -> otpAuthService.sendPasswordResetOtp("acct@example.com"));

                InOrder order = inOrder(tokenRepository, emailService);
                order.verify(tokenRepository).save(any());
                order.verify(emailService).sendOtpEmail(any(), any(), any(), any(), anyInt());
                order.verify(tokenRepository).invalidateAllForUserAndPurpose(active, "PASSWORD_RESET");
        }

        @Test
        void testSendPasswordResetOtp_UnrecognisedStatusDoesNotIssueCode() {
                User odd = user(4, "acct@example.com", "student", "active-ish");
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(odd));

                when(emailService.canDeliver()).thenReturn(true);
                assertDoesNotThrow(() -> otpAuthService.sendPasswordResetOtp("acct@example.com"));

                verifyNoInteractions(tokenRepository);
                verifyNoMoreInteractions(emailService);
        }

        // =====================================================================
        // resetPasswordWithOtp
        // =====================================================================

        private ResetPasswordWithOtpRequest resetRequest(String code, String newPw, String confirmPw) {
                return new ResetPasswordWithOtpRequest("acct@example.com", code, newPw, confirmPw);
        }

        @Test
        void testResetPasswordWithOtp_UnknownEmail_LooksLikeAWrongCode() {
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.empty());

                OtpInvalidException ex = assertThrows(OtpInvalidException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("123456", "a", "a")));

                assertTrue(ex.getMessage().contains("no longer valid"));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                        "pending|This account is not active yet",
                        "suspended|Your account has been suspended. Please contact support",
                        "rejected|This account is not active" })
        void testResetPasswordWithOtp_BlockedStatuses_ThrowAccountStatusException(String status, String message) {
                when(userRepository.findByEmail("acct@example.com"))
                                .thenReturn(Optional.of(user(4, "acct@example.com", "parent", status)));

                AccountStatusException ex = assertThrows(AccountStatusException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("123456", "a", "a")));

                assertEquals(message, ex.getMessage());
                verifyNoInteractions(tokenRepository);
        }

        @Test
        void testResetPasswordWithOtp_NoActiveToken_ThrowsOtpInvalid() {
                User u = user(4, "acct@example.com", "student", "active");
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET"))
                                .thenReturn(Optional.empty());

                OtpInvalidException ex = assertThrows(OtpInvalidException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("123456", "a", "a")));

                assertTrue(ex.getMessage().contains("no longer valid"));
        }

        @Test
        void testResetPasswordWithOtp_ThreeAttemptsUsed_ThrowsTooManyAttempts() {
                User u = user(4, "acct@example.com", "student", "active");
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET"))
                                .thenReturn(Optional.of(token(u, "123456", "PASSWORD_RESET", 3, false)));

                assertThrows(TooManyOtpAttemptsException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("123456", "a", "a")));

                verify(tokenRepository, never()).save(any());
        }

        @Test
        void testResetPasswordWithOtp_ExpiredToken_MarksUsedAndThrowsExpired() {
                User u = user(4, "acct@example.com", "student", "active");
                TwoFactorToken t = token(u, "123456", "PASSWORD_RESET", 0, true);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET")).thenReturn(Optional.of(t));

                assertThrows(OtpExpiredException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("123456", "a", "a")));

                assertTrue(t.isUsed());
                verify(tokenRepository).save(t);
        }

        @Test
        void testResetPasswordWithOtp_WrongCode_ReportsRemainingAttemptsAndKeepsPassword() {
                User u = user(4, "acct@example.com", "student", "active");
                TwoFactorToken t = token(u, "123456", "PASSWORD_RESET", 0, false);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET")).thenReturn(Optional.of(t));

                OtpInvalidException ex = assertThrows(OtpInvalidException.class,
                                () -> otpAuthService.resetPasswordWithOtp(resetRequest("999999", "a", "a")));

                assertTrue(ex.getMessage().contains("2 tries left"));
                assertEquals(1, t.getAttemptCount());
                assertFalse(t.isUsed());
                assertEquals("oldhash", u.getPasswordHash());
                verify(tokenRepository).save(t);
                verify(userRepository, never()).save(any());
        }

        @Test
        void testResetPasswordWithOtp_PasswordMismatch_ThrowsAndDoesNotConsumeToken() {
                User u = user(4, "acct@example.com", "student", "active");
                TwoFactorToken t = token(u, "123456", "PASSWORD_RESET", 0, false);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));

                IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                                () -> otpAuthService
                                                .resetPasswordWithOtp(resetRequest("123456", "NewPass1", "Different")));

                assertTrue(ex.getMessage().contains("do not match"));
                assertFalse(t.isUsed());
                verify(tokenRepository, never()).save(any());
                verifyNoInteractions(passwordEncoder);
                verify(userRepository, never()).save(any());
        }

        @Test
        void testResetPasswordWithOtp_Success_ConsumesTokenAndStoresEncodedPassword() {
                User u = user(4, "acct@example.com", "student", "active");
                TwoFactorToken t = token(u, "123456", "PASSWORD_RESET", 0, false);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET")).thenReturn(Optional.of(t));
                when(passwordEncoder.encode("NewPass1")).thenReturn("newhash");

                otpAuthService.resetPasswordWithOtp(resetRequest(" 123456 ", "NewPass1", "NewPass1"));

                assertTrue(t.isUsed());
                assertEquals("newhash", u.getPasswordHash());
                assertTrue(u.isEmailVerified(), "the code proves the inbox is theirs");
                verify(tokenRepository).save(t);
                verify(userRepository).save(u);
        }

        @Test
        void testResetPasswordWithOtp_CorrectCodeOnThirdAttempt_StillSucceeds() {
                User u = user(4, "acct@example.com", "student", "active");
                TwoFactorToken t = token(u, "123456", "PASSWORD_RESET", 2, false);
                when(userRepository.findByEmail("acct@example.com")).thenReturn(Optional.of(u));
                when(tokenRepository.findLatestUnusedByUserAndPurpose(u, "PASSWORD_RESET")).thenReturn(Optional.of(t));
                when(passwordEncoder.encode("NewPass1")).thenReturn("newhash");

                otpAuthService.resetPasswordWithOtp(resetRequest("123456", "NewPass1", "NewPass1"));

                assertTrue(t.isUsed());
                assertEquals("newhash", u.getPasswordHash());
        }
}
