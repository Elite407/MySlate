package com.olp.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.controller.AuthController;
import com.olp.controller.OtpAuthController;
import com.olp.repository.UserRepository;
import com.olp.service.AuthService;
import com.olp.service.OtpAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The emailed-link password reset is gone: its addresses must be refused without signing in,
 * while the emailed-code flow stays public.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = LegacyPasswordResetLinkSecurityTest.Config.class)
class LegacyPasswordResetLinkSecurityTest {

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, OtpAuthController.class})
    static class Config {
        @Bean TraceIdFilter traceIdFilter() { return new TraceIdFilter(); }
        @Bean CustomAccessDeniedHandler customAccessDeniedHandler() { return new CustomAccessDeniedHandler(); }
        @Bean CustomAuthenticationEntryPoint customAuthenticationEntryPoint() { return new CustomAuthenticationEntryPoint(); }
        @Bean JwtUtil jwtUtil() { return new JwtUtil("legacy-reset-link-security-test-secret-0123456789", 3_600_000L); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean AuthController authController() { return new AuthController(mock(AuthService.class)); }
        @Bean OtpAuthService otpAuthService() { return mock(OtpAuthService.class); }
        @Bean JwtAuthenticationFilter jwtAuthenticationFilter(JwtUtil jwtUtil, UserRepository users) {
            return new JwtAuthenticationFilter(jwtUtil, users, new ObjectMapper().findAndRegisterModules());
        }
    }

    @Autowired WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void oldResetLinkAddressesAreRefusedWithoutSigningIn() throws Exception {
        String body = "{\"email\":\"a@b.test\",\"token\":\"t\",\"newPassword\":\"password1\"}";
        for (String path : new String[]{
                "/api/auth/password-reset/request", "/api/auth/forgot-password",
                "/api/auth/password-reset/confirm", "/api/auth/reset-password"}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/auth/password-reset/confirm").param("token", "t"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void emailedCodeAddressesStayPublic() throws Exception {
        mvc.perform(post("/api/auth/password-reset/send-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@b.test\"}"))
                .andExpect(status().isOk());
    }
}
