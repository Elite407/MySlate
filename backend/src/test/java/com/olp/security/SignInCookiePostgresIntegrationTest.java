package com.olp.security;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.olp.controller.AuthController;
import com.olp.dto.AuthResponse;
import com.olp.dto.LoginRequest;
import com.olp.dto.UserResponse;
import com.olp.entity.User;
import com.olp.repository.UserRepository;
import com.olp.service.AuthService;
import com.olp.service.SignInSessionService;
import com.olp.service.TokenBlacklistService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The sign-in cookie through the real controller, on real PostgreSQL. Everything is rolled back. */
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = "jdbc:postgresql:.*")
class SignInCookiePostgresIntegrationTest {

    private static final String SECRET = "sign-in-cookie-integration-test-secret-0123456789";

    private final UserRepository users = mock(UserRepository.class);
    private final AuthService auth = mock(AuthService.class);
    private final JwtUtil jwt = new JwtUtil(SECRET, 86_400_000L);
    private Connection connection;
    private JdbcTemplate jdbc;
    private User parent;
    private MockMvc mvc;

    @BeforeEach
    void connect() throws Exception {
        connection = new DriverManagerDataSource(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_USERNAME", "postgres"),
                System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", "postgres")).getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        for (String migration : new String[]{"V32__ended_sessions.sql", "V33__sign_in_sessions.sql"}) {
            jdbc.execute(new ClassPathResource("db/migration/" + migration).getContentAsString(StandardCharsets.UTF_8));
        }
        jdbc.execute("ALTER TABLE sign_in_sessions ADD COLUMN IF NOT EXISTS parent_locked BOOLEAN NOT NULL DEFAULT FALSE");
        parent = new User("Pat", "cookie-test@example.com", "x", "parent", "active");
        parent.setId(jdbc.queryForObject("INSERT INTO users (name, email, password_hash, role) "
                + "VALUES ('Pat', 'cookie-test@example.com', 'x', 'parent') RETURNING id", Integer.class));
        when(users.findById(parent.getId())).thenReturn(Optional.of(parent));
        when(auth.login(any(LoginRequest.class))).thenAnswer(call -> new AuthResponse("ok", "access",
                new UserResponse(parent.getId(), "Pat", parent.getEmail(), "parent", "active")));

        jwt.setAccessExpirationMs(900_000L);
        AuthController controller = new AuthController(auth);
        controller.setSignInCookie(new SignInCookie(new SignInSessionService(jdbc, users, SECRET, 86_400_000L), jwt, true));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void rollBack() throws Exception {
        connection.rollback();
        connection.close();
    }

    private MockHttpServletResponse signIn(String keep, Cookie... existing) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"cookie-test@example.com\",\"password\":\"secret-password\"}");
        if (keep != null) request.header(SignInCookie.KEEP_HEADER, keep);
        if (existing.length > 0) request.cookie(existing);
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse renew(Cookie cookie) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/auth/refresh");
        if (cookie != null) request.cookie(cookie);
        return mvc.perform(request).andReturn().getResponse();
    }

    private Cookie cookieOf(MockHttpServletResponse response) {
        return response.getCookie(SignInCookie.NAME);
    }

    private int sessions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sign_in_sessions WHERE user_id = ?", Integer.class, parent.getId());
    }

    @Test
    void scriptsAndOtherSitesCannotUseTheCookie() throws Exception {
        String header = signIn(null).getHeader("Set-Cookie");
        for (String part : new String[]{"HttpOnly", "Secure", "SameSite=Strict", "Path=/api/auth", "Max-Age=86"}) {
            assertTrue(header.contains(part), part + " missing from the cookie");
        }
        assertFalse(signIn("false").getHeader("Set-Cookie").contains("Max-Age"), "forgotten when the browser closes");
    }

    @Test
    void theCookieBecomesAnAccessTokenAndChangesEachTime() throws Exception {
        Cookie first = cookieOf(signIn(null));
        MockHttpServletResponse renewed = renew(first);
        assertEquals(200, renewed.getStatus());
        assertTrue(renewed.getContentAsString().contains("cookie-test@example.com"));
        Cookie second = cookieOf(renewed);
        assertNotEquals(first.getValue(), second.getValue());
        assertEquals(200, renew(second).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sign_in_sessions WHERE secret_hash = ? OR previous_hash = ?", Integer.class,
                second.getValue().split("\\.")[1], second.getValue().split("\\.")[1]), "only hashes are stored");
    }

    @Test
    void twoTabsOrALostReplyDoNotSignAnyoneOut() throws Exception {
        Cookie first = cookieOf(signIn(null));
        Cookie one = cookieOf(renew(first));
        MockHttpServletResponse again = renew(first);
        assertEquals(200, again.getStatus());
        assertEquals(one.getValue(), cookieOf(again).getValue());
        assertEquals(200, renew(one).getStatus());
    }

    @Test
    void anOldCopyOfTheCookieEndsTheSignIn() throws Exception {
        Cookie stolen = cookieOf(signIn(null));
        Cookie current = cookieOf(renew(stolen));
        jdbc.update("UPDATE sign_in_sessions SET renewed_at = NOW() - INTERVAL '3 minutes' WHERE user_id = ?", parent.getId());
        MockHttpServletResponse refused = renew(stolen);
        assertEquals(401, refused.getStatus());
        assertEquals(0, cookieOf(refused).getMaxAge());
        assertEquals(401, renew(current).getStatus());
    }

    @Test
    void signingOutResettingThePasswordAndSuspensionEndIt() throws Exception {
        Cookie signedOut = cookieOf(signIn(null));
        assertEquals(0, cookieOf(mvc.perform(post("/api/auth/logout").cookie(signedOut)).andReturn().getResponse()).getMaxAge());
        assertEquals(401, renew(signedOut).getStatus());

        Cookie beforeReset = cookieOf(signIn(null));
        TokenBlacklistService tokens = new TokenBlacklistService();
        tokens.setJdbcTemplate(jdbc);
        tokens.revokeAllUserTokens(parent.getId());
        assertEquals(401, renew(beforeReset).getStatus());

        Cookie suspended = cookieOf(signIn(null));
        parent.setAccountStatus("suspended");
        assertEquals(401, renew(suspended).getStatus());
        assertEquals(0, sessions());
    }

    @Test
    void signingInAgainReplacesTheOldSignInAndItEndsOnTime() throws Exception {
        Cookie first = cookieOf(signIn(null));
        Cookie second = cookieOf(signIn(null, first));
        assertEquals(1, sessions());
        jdbc.update("UPDATE sign_in_sessions SET expires_at = NOW() - INTERVAL '1 second' WHERE user_id = ?", parent.getId());
        assertEquals(401, renew(second).getStatus());
    }

    @Test
    void nonsenseIsRefused() throws Exception {
        assertEquals(401, renew(null).getStatus());
        for (String value : new String[]{"", "x", "a.b", "3f0c1a52-6a5e-4a7e-9d51-0d3f6c1b2a11.guess", "x".repeat(500)}) {
            assertEquals(401, renew(new Cookie(SignInCookie.NAME, value)).getStatus());
        }
    }

    private int parentRequest(String token, String path, jakarta.servlet.FilterChain controller) throws Exception {
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, users, new ObjectMapper().findAndRegisterModules());
        filter.setParentLock(new ParentLock(jdbc));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            filter.doFilter(request, response, controller);
        } finally {
            SecurityContextHolder.clearContext();
        }
        return response.getStatus();
    }

    private String tokenIn(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString()).get("token").asText();
    }

    @Test
    void aNewTabIsLockedWhileAChildPractises() throws Exception {
        ParentLock lock = new ParentLock(jdbc);
        MockHttpServletResponse signedIn = signIn(null);
        String firstTab = tokenIn(signedIn);
        String otherDevice = tokenIn(signIn(null));
        assertEquals(200, parentRequest(firstTab, "/api/parent/children/1/session", (q, r) -> lock.lock()));

        String newTab = tokenIn(renew(cookieOf(signedIn)));
        for (String token : new String[]{firstTab, newTab}) {
            for (String path : new String[]{"/api/parent/children", "/api/%70arent/children", "/api/parent/verify-exit/x"}) {
                assertEquals(423, parentRequest(token, path, (q, r) -> fail("reached " + path)));
            }
        }
        assertEquals(200, parentRequest(otherDevice, "/api/parent/children", (q, r) -> {}), "the parent's own phone stays open");

        assertEquals(200, parentRequest(newTab, "/api/parent/verify-exit", (q, r) -> lock.unlock()));
        assertEquals(200, parentRequest(firstTab, "/api/parent/children", (q, r) -> {}));

        jdbc.update("DELETE FROM sign_in_sessions WHERE user_id = ?", parent.getId());
        assertEquals(401, parentRequest(firstTab, "/api/parent/children", (q, r) -> fail("the sign-in is over")));
    }
}
