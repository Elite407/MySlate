package com.olp.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthRateFilterTest {

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private FilterChain chain;

    private AuthRateFilter filter;

    @BeforeEach
    void setUp() {
        filter = new AuthRateFilter(redis);
    }

    @Test
    void shouldNotFilter_filtersOnlyPostOtpRoutes() {
        MockHttpServletRequest getOtp = new MockHttpServletRequest("GET", "/api/auth/otp/send");
        assertTrue(filter.shouldNotFilter(getOtp));

        MockHttpServletRequest getCourses = new MockHttpServletRequest("GET", "/api/courses");
        assertTrue(filter.shouldNotFilter(getCourses));

        for (String path : List.of(
                "/api/auth/login",
                "/api/auth/register",
                "/api/auth/google",
                "/api/auth/password-reset/send-otp",
                "/api/auth/password-reset/reset"
        )) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/ctx" + path);
            req.setContextPath("/ctx");
            assertFalse(filter.shouldNotFilter(req), "Expected filter to apply to " + path);
        }

        // An -otp suffix alone is not matched
        MockHttpServletRequest otherOtp = new MockHttpServletRequest("POST", "/api/other/send-otp");
        assertTrue(filter.shouldNotFilter(otherOtp));
    }

    @Test
    @SuppressWarnings("unchecked")
    void doFilterInternal_enforces30ThresholdAndTrustedProxyHeader() throws Exception {
        ReflectionTestUtils.setField(filter, "trustedProxy", "10.0.0.0/8");

        // Trusted proxy uses validated X-Real-IP and allows count == 30 boundary
        MockHttpServletRequest trustedReq = new MockHttpServletRequest("POST", "/api/auth/password-reset/send-otp");
        trustedReq.setRemoteAddr("10.1.2.3");
        trustedReq.addHeader("X-Real-IP", "203.0.113.5");
        MockHttpServletResponse okResp = new MockHttpServletResponse();

        when(redis.execute(any(RedisScript.class), eq(List.of("olp:auth:attempts:203.0.113.5")))).thenReturn(30L);
        filter.doFilterInternal(trustedReq, okResp, chain);
        verify(chain).doFilter(trustedReq, okResp);
        assertEquals(200, okResp.getStatus());

        // Count == 31 triggers 429 + Retry-After header and stops chain
        MockHttpServletResponse blockedResp = new MockHttpServletResponse();
        when(redis.execute(any(RedisScript.class), eq(List.of("olp:auth:attempts:203.0.113.5")))).thenReturn(31L);
        filter.doFilterInternal(trustedReq, blockedResp, chain);
        assertEquals(429, blockedResp.getStatus());
        assertEquals("60", blockedResp.getHeader("Retry-After"));
        assertTrue(blockedResp.getContentAsString().contains("\"status\":429"));
        verifyNoMoreInteractions(chain);

        // Untrusted remoteAddr ignores X-Real-IP; null Redis result also returns 429
        MockHttpServletRequest untrustedReq = new MockHttpServletRequest("POST", "/api/auth/password-reset/send-otp");
        untrustedReq.setRemoteAddr("192.168.1.9");
        untrustedReq.addHeader("X-Real-IP", "203.0.113.5");
        MockHttpServletResponse nullCountResp = new MockHttpServletResponse();
        when(redis.execute(any(RedisScript.class), eq(List.of("olp:auth:attempts:192.168.1.9")))).thenReturn(null);
        filter.doFilterInternal(untrustedReq, nullCountResp, chain);
        assertEquals(429, nullCountResp.getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToInMemoryLimiterWhenRedisIsUnavailable() throws Exception {
        StringRedisTemplate localRedis = mock(StringRedisTemplate.class);
        when(localRedis.execute(any(RedisScript.class), anyList()))
                .thenThrow(new RedisConnectionFailureException("Cannot connect to localhost:6379"));

        AuthRateFilter localFilter = new AuthRateFilter(localRedis);
        FilterChain localChain = mock(FilterChain.class);

        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/password-reset/send-otp");
            req.setRemoteAddr("10.0.0.1");
            MockHttpServletResponse res = new MockHttpServletResponse();
            localFilter.doFilter(req, res, localChain);
            assertEquals(200, res.getStatus());
        }
        verify(localChain, times(30)).doFilter(any(), any());

        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/auth/password-reset/send-otp");
        blockedReq.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        localFilter.doFilter(blockedReq, blockedRes, localChain);
        assertEquals(429, blockedRes.getStatus());
    }

    /** Tries that get through out of {@code tries}, on Render, with a different made-up family address each time if null. */
    private int allowed(AuthRateFilter onRender, int tries, String caller, String family) throws Exception {
        int passed = 0;
        for (int i = 0; i < tries; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
            request.setRemoteAddr("172.64.0." + i % 250); // Cloudflare's side of the connection changes all the time.
            request.addHeader("CF-Connecting-IP", caller);
            if (!"none".equals(family)) request.addHeader("X-Vercel-Forwarded-For", family != null ? family : "198.51.100." + i % 250 + ":" + i);
            MockHttpServletResponse response = new MockHttpServletResponse();
            onRender.doFilterInternal(request, response, mock(FilterChain.class));
            if (response.getStatus() == 200) passed++;
        }
        return passed;
    }

    @Test
    void familiesOnTheWebsiteHaveTheirOwnLimitButFakingOneIsStillLimited() throws Exception {
        AuthRateFilter onRender = new AuthRateFilter(new AttemptLimiter(null));
        ReflectionTestUtils.setField(onRender, "onRender", true);

        assertEquals(30, allowed(onRender, 40, "76.76.21.1", "49.36.1.2"), "one family through the website");
        assertEquals(20, allowed(onRender, 20, "76.76.21.1", "49.36.9.9"), "another family is not held back by the first");
        assertEquals(30, allowed(onRender, 40, "203.0.113.50", "none"), "someone calling the server directly");
        assertEquals(300, allowed(onRender, 400, "203.0.113.51", null), "a new made-up family each time does not help for long");
    }
}
