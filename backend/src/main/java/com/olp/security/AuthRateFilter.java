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
    /** For an address that many families share, such as one of our website's servers. */
    private static final AttemptLimiter.Rule PER_SHARED_ADDRESS = new AttemptLimiter.Rule("olp:auth:shared:", 300, 60_000L);
    private static final String ADDRESS = "[0-9a-fA-F:.]{2,45}";

    private final AttemptLimiter limiter;

    @Autowired
    public AuthRateFilter(AttemptLimiter limiter) { this.limiter = limiter; }

    public AuthRateFilter(StringRedisTemplate redis) { this(new AttemptLimiter(redis)); }

    @org.springframework.beans.factory.annotation.Value("${app.auth.trusted-proxy:}")
    private String trustedProxy = "";

    /** Render sets this itself. Its servers can only be reached through Cloudflare, which writes CF-Connecting-IP. */
    @org.springframework.beans.factory.annotation.Value("${RENDER:false}")
    private boolean onRender = false;

    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean authOrOtpRoute = path.equals("/api/auth/login")
                || path.equals("/api/auth/register")
                || path.equals("/api/auth/google")
                || path.equals("/api/auth/demo")
                || path.equals("/api/auth/parent-consent/confirm")
                || path.equals("/api/auth/weekly-note/stop")
                || path.equals("/api/auth/password-reset/send-otp")
                || path.equals("/api/auth/password-reset/reset");
        return !"POST".equals(request.getMethod()) || !authOrOtpRoute;
    }

    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String client = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        boolean sharedIsBusy = false;
        if (onRender) {
            // Measured live (issue 68): a caller cannot forge CF-Connecting-IP, but for sign-ins through our website it
            // is Vercel's address. Vercel names the family in its own header. Someone calling us directly could make
            // that one up, so it only divides a wider limit on the address that cannot be forged.
            String caller = addressIn(request, "CF-Connecting-IP", client);
            client = addressIn(request, "X-Vercel-Forwarded-For", caller);
            sharedIsBusy = !client.equals(caller) && !limiter.allow(PER_SHARED_ADDRESS, caller);
        } else if (!trustedProxy.isBlank() && new org.springframework.security.web.util.matcher.IpAddressMatcher(trustedProxy).matches(client)
                && forwarded != null && forwarded.matches(ADDRESS)) {
            client = forwarded;
        }
        if (sharedIsBusy || !limiter.allow(PER_ADDRESS, client)) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"status\":429,\"message\":\"Too many attempts. Try again in a minute.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String addressIn(HttpServletRequest request, String header, String otherwise) {
        String value = request.getHeader(header);
        return value != null && value.trim().matches(ADDRESS) ? value.trim() : otherwise;
    }
}
