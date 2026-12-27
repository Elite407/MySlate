package com.olp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.controller.AuthController;
import com.olp.controller.OtpAuthController;
import com.olp.dto.ApiResponse;
import com.olp.dto.SendOtpResponse;
import com.olp.entity.User;
import com.olp.repository.UserRepository;
import com.olp.service.AuthService;
import com.olp.service.OtpAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The emailed code is the only way to reset a password without signing in; the old emailed link is gone. */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = PasswordResetRouteSecurityTest.Config.class)
class PasswordResetRouteSecurityTest {

    /** Holds what each old address used to need, so a refusal is never just a missing field. */
    private static final String OLD_LINK_BODY =
            "{\"email\":\"pat@family.test\",\"token\":\"t\",\"newPassword\":\"a-new-password\",\"confirmPassword\":\"a-new-password\"}";

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, AuthController.class, OtpAuthController.class})
    static class Config {
        @Bean TraceIdFilter traceIdFilter() { return new TraceIdFilter(); }
        @Bean CustomAccessDeniedHandler customAccessDeniedHandler() { return new CustomAccessDeniedHandler(); }
        @Bean CustomAuthenticationEntryPoint customAuthenticationEntryPoint() { return new CustomAuthenticationEntryPoint(); }
        @Bean JwtUtil jwtUtil() { return new JwtUtil("password-reset-route-security-test-secret-0123456789", 3_600_000L); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean JwtAuthenticationFilter jwtAuthenticationFilter(JwtUtil jwtUtil, UserRepository users) {
            return new JwtAuthenticationFilter(jwtUtil, users, new ObjectMapper().findAndRegisterModules());
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository userRepository;
    @MockBean AuthService authService;
    @MockBean OtpAuthService otpAuthService;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        reset(userRepository);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/auth/password-reset/request",
            "POST, /api/auth/forgot-password",
            "GET,  /api/auth/password-reset/confirm",
            "POST, /api/auth/password-reset/confirm",
            "POST, /api/auth/reset-password"
    })
    void theOldLinkAddressesAreGone(String method, String path) throws Exception {
        mvc.perform(oldLinkRequest(method, path)).andExpect(status().isUnauthorized());

        User parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        when(userRepository.findById(7)).thenReturn(Optional.of(parent));
        mvc.perform(oldLinkRequest(method, path).header("Authorization", "Bearer " + jwtUtil.generateToken(7, "parent")))
                .andExpect(status().isNotFound());

        verifyNoInteractions(authService, otpAuthService);
    }

    private static MockHttpServletRequestBuilder oldLinkRequest(String method, String path) {
        return request(HttpMethod.valueOf(method), path).param("token", "t")
                .contentType(MediaType.APPLICATION_JSON).content(OLD_LINK_BODY);
    }

    @Test
    void theEmailedCodeStillWorksWithoutSigningIn() throws Exception {
        when(otpAuthService.sendPasswordResetOtp("pat@family.test")).thenReturn(new SendOtpResponse("sent", "p***@family.test"));

        mvc.perform(post("/api/auth/password-reset/send-otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"pat@family.test\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/auth/password-reset/reset").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"pat@family.test\",\"otpCode\":\"123456\",\"newPassword\":\"a-new-password\",\"confirmPassword\":\"a-new-password\"}"))
                .andExpect(status().isOk());

        verify(otpAuthService).sendPasswordResetOtp("pat@family.test");
        verify(otpAuthService).resetPasswordWithOtp(any());
    }

    @Test
    void verifyingAnEmailAddressStillWorksWithoutSigningIn() throws Exception {
        when(authService.verifyEmail("t")).thenReturn(new ApiResponse(true, "Email verified successfully."));

        mvc.perform(get("/api/auth/verify-email").param("token", "t").accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk());
    }
}
