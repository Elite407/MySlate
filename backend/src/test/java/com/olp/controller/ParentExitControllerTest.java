package com.olp.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.User;
import com.olp.exception.GlobalExceptionHandler;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.UserRepository;
import com.olp.security.CustomAccessDeniedHandler;
import com.olp.security.CustomAuthenticationEntryPoint;
import com.olp.security.JwtAuthenticationFilter;
import com.olp.security.JwtUtil;
import com.olp.security.SecurityConfig;
import com.olp.security.TraceIdFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = ParentExitControllerTest.Config.class)
class ParentExitControllerTest {

    static final String SECRET = "parent-exit-controller-test-secret-0123456789";

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, ParentExitController.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean TraceIdFilter traceIdFilter() { return new TraceIdFilter(); }
        @Bean CustomAccessDeniedHandler customAccessDeniedHandler() { return new CustomAccessDeniedHandler(); }
        @Bean CustomAuthenticationEntryPoint customAuthenticationEntryPoint() { return new CustomAuthenticationEntryPoint(); }
        @Bean JwtUtil jwtUtil() { return new JwtUtil(SECRET, 3_600_000L); }
        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(4); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean ChildProfileRepository childProfileRepository() { return mock(ChildProfileRepository.class); }
        @Bean JwtAuthenticationFilter jwtAuthenticationFilter(JwtUtil jwtUtil, UserRepository users, ChildProfileRepository children) {
            JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtUtil, users, new ObjectMapper().findAndRegisterModules());
            filter.setChildProfileRepository(children);
            return filter;
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtUtil jwtUtil;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserRepository userRepository;
    @Autowired ChildProfileRepository childRepository;

    MockMvc mvc;
    User parent;
    User googleParent;
    User noPasswordParent;
    User student;
    ChildProfile child;

    @BeforeEach
    void setUp() {
        reset(userRepository, childRepository);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        parent = new User("Pat Parent", "pat@family.test", passwordEncoder.encode("GoodPass123!"), "parent", "active");
        parent.setId(7);

        googleParent = new User("Gina Google", "gina@family.test", passwordEncoder.encode(UUID.randomUUID().toString()), "parent", "active");
        googleParent.setId(8);

        noPasswordParent = new User("Nora NoPass", "nora@family.test", "", "parent", "active");
        noPasswordParent.setId(9);

        student = new User("Stu Student", "stu@example.test", passwordEncoder.encode("StuPass123!"), "student", "active");
        student.setId(10);

        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);

        when(userRepository.findById(7)).thenReturn(Optional.of(parent));
        when(userRepository.findById(8)).thenReturn(Optional.of(googleParent));
        when(userRepository.findById(9)).thenReturn(Optional.of(noPasswordParent));
        when(userRepository.findById(10)).thenReturn(Optional.of(student));
        when(childRepository.findByIdWithParent(100)).thenReturn(Optional.of(child));
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void verifyExitSucceedsForParentWithMatchingPassword() throws Exception {
        String token = jwtUtil.generateToken(7, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"GoodPass123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));
    }

    @Test
    void verifyExitReturns403ForWrongPasswordWithoutReturning401() throws Exception {
        String token = jwtUtil.generateToken(7, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"WrongPassword!\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value(containsString("Sign out & re-authenticate")));
    }

    @Test
    void verifyExitReturns403WithGoogleGuidanceForSsoRandomPasswordAccount() throws Exception {
        String token = jwtUtil.generateToken(8, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"NotTheirGooglePassword\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(containsString("Google")));
    }

    @Test
    void verifyExitReturns400ForAccountWithBlankStoredPasswordHash() throws Exception {
        String token = jwtUtil.generateToken(9, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"anything\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("sign out and re-authenticate")));
    }

    @Test
    void verifyExitReturns400ForNullStoredPasswordHash() throws Exception {
        noPasswordParent.setPasswordHash(null);
        String token = jwtUtil.generateToken(9, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"anything\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("No password is set")));
    }

    @Test
    void verifyExitReturns400ForMissingOrBlankPasswordInput() throws Exception {
        String token = jwtUtil.generateToken(7, "parent");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Please enter your parent account password")));

        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Please enter your parent account password")));
    }

    @Test
    void verifyExitRejectsStudentChildAndAnonymousCallers() throws Exception {
        String studentToken = jwtUtil.generateToken(10, "student");
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(studentToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"StuPass123!\"}"))
                .andExpect(status().isForbidden());

        String childToken = jwtUtil.generateChildSessionToken(100, 7, "6-7", 600_000L);
        mvc.perform(post("/api/parent/verify-exit")
                        .header("Authorization", bearer(childToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"GoodPass123!\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/parent/verify-exit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"GoodPass123!\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void guessingThePasswordIsLimited() {
        ParentExitController controller = new ParentExitController(userRepository, passwordEncoder);
        controller.setAttempts(new com.olp.security.AttemptLimiter(null));
        var wrong = new ParentExitController.VerifyExitRequest("guess");
        for (int i = 0; i < 10; i++) {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> controller.verifyExit(parent, wrong));
        }
        org.junit.jupiter.api.Assertions.assertThrows(com.olp.exception.TooManyOtpAttemptsException.class,
                () -> controller.verifyExit(parent, new ParentExitController.VerifyExitRequest("GoodPass123!")));
    }

    @Test
    void verifyExitRejectsSuspendedOrMissingParentWhenCalledDirectly() {
        ParentExitController controller = new ParentExitController(userRepository, passwordEncoder);
        parent.setAccountStatus("suspended");

        org.junit.jupiter.api.Assertions.assertThrows(
                com.olp.exception.AccountStatusException.class,
                () -> controller.verifyExit(parent, new ParentExitController.VerifyExitRequest("GoodPass123!")));

        when(userRepository.findById(7)).thenReturn(Optional.empty());
        org.junit.jupiter.api.Assertions.assertThrows(
                com.olp.exception.ResourceNotFoundException.class,
                () -> controller.verifyExit(parent, new ParentExitController.VerifyExitRequest("GoodPass123!")));

        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.security.access.AccessDeniedException.class,
                () -> controller.verifyExit(student, new ParentExitController.VerifyExitRequest("StuPass123!")));
    }
}
