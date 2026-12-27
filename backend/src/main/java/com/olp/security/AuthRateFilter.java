package com.olp.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

@Component
@Order(1)
public class AuthRateFilter extends OncePerRequestFilter {
    private static final AttemptLimiter.Rule PER_ADDRESS = new AttemptLimiter.Rule("olp:auth:attempts:", 30, 60_000L);

    private final AttemptLimiter limiter;

    @Autowired
    public AuthRateFilter(AttemptLimiter limiter) { this.limiter = limiter; }

    public AuthRateFilter(StringRedisTemplate redis) { this(new AttemptLimiter(redis)); }

    @org.springframework.beans.factory.annotation.Value("${app.auth.trusted-proxy:}")
    private String trustedProxy = "";

    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean authOrOtpRoute = path.equals("/api/auth/login")
                || path.equals("/api/auth/register")
                || path.equals("/api/auth/google")
                || path.equals("/api/auth/demo")
                || path.equals("/api/auth/parent-consent/confirm")
                || path.equals("/api/auth/weekly-note/stop")
                || path.equals("/api/auth/password-reset/send-otp")
                || path.equals("/api/auth/password-reset/request")
                || path.equals("/api/auth/password-reset/confirm")
                || path.equals("/api/auth/forgot-password")
                || path.equals("/api/auth/reset-password")
                || path.equals("/api/auth/password-reset/reset");
        return !"POST".equals(request.getMethod()) || !authOrOtpRoute;
    }

    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String client = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        if (!trustedProxy.isBlank() && new org.springframework.security.web.util.matcher.IpAddressMatcher(trustedProxy).matches(client)
                && forwarded != null && forwarded.matches("[0-9a-fA-F:.]{2,45}")) {
            client = forwarded;
        }
        if (!limiter.allow(PER_ADDRESS, client)) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"status\":429,\"message\":\"Too many attempts. Try again in a minute.\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
