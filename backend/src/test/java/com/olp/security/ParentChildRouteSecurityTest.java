package com.olp.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.controller.ParentController;
import com.olp.controller.ParentSafetyController;
import com.olp.controller.SlateController;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.User;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.ChildSafetyEventRepository;
import com.olp.repository.UserRepository;
import com.olp.service.AdaptiveQuizService;
import com.olp.service.ChildProfileService;
import com.olp.service.ChildSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Option B identity boundary, exercised through the real SecurityConfig chain with real JWTs:
 * parents reach /api/parent/**, child learning sessions reach /api/slate/** and nothing else.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = ParentChildRouteSecurityTest.Config.class)
class ParentChildRouteSecurityTest {

    static final String SECRET = "parent-child-route-security-test-secret-0123456789";

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, ParentController.class, ParentSafetyController.class, SlateController.class})
    static class Config {
        @Bean TraceIdFilter traceIdFilter() { return new TraceIdFilter(); }
        @Bean CustomAccessDeniedHandler customAccessDeniedHandler() { return new CustomAccessDeniedHandler(); }
        @Bean CustomAuthenticationEntryPoint customAuthenticationEntryPoint() { return new CustomAuthenticationEntryPoint(); }
        @Bean JwtUtil jwtUtil() { return new JwtUtil(SECRET, 3_600_000L); }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean ChildProfileRepository childProfileRepository() { return mock(ChildProfileRepository.class); }
        @Bean JwtAuthenticationFilter jwtAuthenticationFilter(JwtUtil jwtUtil, UserRepository users, ChildProfileRepository children) {
            // Spring Boot's mapper has the Java-time module; mirror it so error bodies (with a timestamp) serialise.
            JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtUtil, users, new ObjectMapper().findAndRegisterModules());
            filter.setChildProfileRepository(children);
            return filter;
        }
        @Bean ChildSafetyEventRepository childSafetyEventRepository() { return mock(ChildSafetyEventRepository.class); }
        @Bean AdaptiveQuizService adaptiveQuizService() { return mock(AdaptiveQuizService.class); }
        @Bean ChildSafetyService childSafetyService(ChildSafetyEventRepository events) { return new ChildSafetyService(events); }
        @Bean ChildProfileService childProfileService(ChildProfileRepository children, JwtUtil jwtUtil) {
            return new ChildProfileService(children, new BCryptPasswordEncoder(4), jwtUtil, 90);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository userRepository;
    @Autowired ChildProfileRepository childRepository;

    MockMvc mvc;
    User parent;
    User student;
    ChildProfile child;

    @BeforeEach
    void setUp() {
        reset(userRepository, childRepository);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        student = new User("Stu", "stu@x.test", "hash", "student", "active");
        student.setId(8);
        when(userRepository.findById(7)).thenReturn(Optional.of(parent));
        when(userRepository.findById(8)).thenReturn(Optional.of(student));

        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
        when(childRepository.findByIdWithParent(100)).thenReturn(Optional.of(child));
        when(childRepository.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        when(childRepository.findActiveByParentId(7)).thenReturn(List.of(child));
        when(childRepository.save(any(ChildProfile.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private String bearer(String token) { return "Bearer " + token; }
    private String parentToken() { return jwtUtil.generateToken(7, "parent"); }
    private String studentToken() { return jwtUtil.generateToken(8, "student"); }
    private String childToken() { return jwtUtil.generateChildSessionToken(100, 7, "6-7", 600_000L); }

    // ---- parents ----------------------------------------------------------------------

    @Test
    void parentLoginTokenIsAcceptedAndListsChildren() throws Exception {
        // Before V19 the filter hard-coded student/instructor/admin/sub_admin and 401'd every parent token.
        mvc.perform(get("/api/parent/children").header("Authorization", bearer(parentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nickname").value("Mia"))
                .andExpect(jsonPath("$[0].quickPinHash").doesNotExist());
    }

    /** No actuator runs in this test, so an open address ends in 404 and a closed one never gets that far. */
    @Test
    void onlyHealthAndTheRunningCommitArePublic() throws Exception {
        mvc.perform(get("/actuator/info")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void parentCanCreateAChild() throws Exception {
        mvc.perform(post("/api/parent/children").header("Authorization", bearer(parentToken()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"Leo\",\"ageBand\":\"4-5\",\"avatarKey\":\"fox\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").value("Leo"))
                .andExpect(jsonPath("$.ageBand").value("4-5"));
    }

    @Test
    void nonParentsAndAnonymousCannotReachParentRoutes() throws Exception {
        mvc.perform(get("/api/parent/children").header("Authorization", bearer(studentToken())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/parent/children")).andExpect(status().isUnauthorized());
    }

    @Test
    void parentTokenCannotActAsAChildOnTheSlate() throws Exception {
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(parentToken())))
                .andExpect(status().isForbidden());
    }

    // ---- child sessions ----------------------------------------------------------------

    @Test
    void endToEndParentUnlocksChildWhoUsesTheSlate() throws Exception {
        String body = mvc.perform(post("/api/parent/children/100/session").header("Authorization", bearer(parentToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.child.nickname").value("Mia"))
                .andReturn().getResponse().getContentAsString();
        String childToken = new ObjectMapper().readTree(body).path("token").asText();

        mvc.perform(get("/api/slate/me").header("Authorization", bearer(childToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.childProfileId").value(100))
                .andExpect(jsonPath("$.nickname").value("Mia"))
                .andExpect(jsonPath("$.ageBand").value("6-7"));
    }

    @Test
    void childTokenIsRefusedEverywhereOutsideTheSlate() throws Exception {
        for (String path : List.of("/api/parent/children", "/api/payments/my-transactions", "/api/student/dashboard",
                "/api/courses/1/enroll", "/media/x.pdf", "/api/auth/me")) {
            String body = mvc.perform(get(path).header("Authorization", bearer(childToken())))
                    .andExpect(status().isForbidden())
                    .andReturn().getResponse().getContentAsString();
            JsonNode json = new ObjectMapper().readTree(body);
            assertEquals("Child sessions can only use the learning studio", json.path("message").asText(), path);
        }
    }

    @Test
    void childTokenCannotUnlockAnotherChild() throws Exception {
        mvc.perform(post("/api/parent/children/100/session").header("Authorization", bearer(childToken())))
                .andExpect(status().isForbidden());
    }

    @Test
    void archivingTheChildEndsTheSessionImmediately() throws Exception {
        child.setActive(false);
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(childToken())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void suspendingTheParentEndsTheChildSession() throws Exception {
        parent.setAccountStatus("suspended");
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(childToken())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenNamingTheWrongParentIsRejected() throws Exception {
        String forged = jwtUtil.generateChildSessionToken(100, 999, "6-7", 600_000L);
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(forged)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredChildTokenIsRejected() throws Exception {
        String expired = jwtUtil.generateChildSessionToken(100, 7, "6-7", -1_000L);
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(expired)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousCannotReachTheSlate() throws Exception {
        mvc.perform(get("/api/slate/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void ageBandComesFromTheDatabaseNotTheToken() throws Exception {
        child.setAgeBand("8-9"); // parent edited it after the token was issued as 6-7
        mvc.perform(get("/api/slate/me").header("Authorization", bearer(childToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ageBand").value("8-9"));
    }

    @Test
    void parentReadsSafetyFeedButChildTokenCannot() throws Exception {
        mvc.perform(get("/api/parent/safety-events").header("Authorization", bearer(parentToken())))
                .andExpect(status().isOk());
        mvc.perform(get("/api/parent/safety-events").header("Authorization", bearer(childToken())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/parent/safety-events").header("Authorization", bearer(studentToken())))
                .andExpect(status().isForbidden());
    }
}
