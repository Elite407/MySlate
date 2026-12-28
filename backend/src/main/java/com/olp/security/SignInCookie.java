package com.olp.security;

import com.olp.dto.AuthResponse;
import com.olp.dto.UserResponse;
import com.olp.entity.User;
import com.olp.service.SignInSessionService;
import com.olp.service.SignInSessionService.SignIn;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The cookie that keeps a parent signed in. Scripts cannot read it, other sites cannot send it (SameSite=Strict),
 * and it only goes to the sign-in endpoints, so everything else still needs the access token.
 */
@Component
public class SignInCookie {

    public static final String NAME = "myslate_sign_in";
    /** Sent with a sign-in as "false" when the parent didn't tick "keep me signed in". */
    public static final String KEEP_HEADER = "X-Keep-Signed-In";
    private static final String PATH = "/api/auth";

    private final SignInSessionService sessions;
    private final JwtUtil jwt;
    private final boolean secure;

    public SignInCookie(SignInSessionService sessions, JwtUtil jwt, @Value("${app.auth.cookie-secure:true}") boolean secure) {
        this.sessions = sessions;
        this.jwt = jwt;
        this.secure = secure;
    }

    /** Adds the cookie to a successful sign-in, replacing whichever sign-in this browser had. */
    public void start(AuthResponse signedIn, HttpServletRequest request, HttpServletResponse response) {
        if (signedIn == null || signedIn.getToken() == null) return;
        sessions.end(read(request));
        boolean keep = !"false".equalsIgnoreCase(request.getHeader(KEEP_HEADER));
        SignIn signIn = sessions.start(signedIn.getUser().getId(), keep);
        signedIn.setToken(jwt.generateToken(signedIn.getUser().getId(), signedIn.getUser().getRole(), signIn.id()));
        write(signIn, response);
    }

    /** A new access token for the browser's cookie, or empty when it has to sign in again. */
    public Optional<AuthResponse> renew(HttpServletRequest request, HttpServletResponse response) {
        Optional<SignIn> renewed = sessions.renew(read(request));
        if (renewed.isEmpty()) {
            clear(response);
            return Optional.empty();
        }
        write(renewed.get(), response);
        User user = renewed.get().user();
        return Optional.of(new AuthResponse("Signed in", jwt.generateToken(user.getId(), user.getRole(), renewed.get().id()),
                new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), user.getAccountStatus())));
    }

    public void end(HttpServletRequest request, HttpServletResponse response) {
        sessions.end(read(request));
        clear(response);
    }

    private static String read(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, NAME);
        return cookie == null ? null : cookie.getValue();
    }

    private void write(SignIn signIn, HttpServletResponse response) {
        // Without an age, the browser forgets the cookie when it closes.
        add(response, signIn.cookie(), signIn.keepSignedIn() ? Duration.between(Instant.now(), signIn.expiresAt()) : Duration.ofSeconds(-1));
    }

    private void clear(HttpServletResponse response) {
        add(response, "", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String value, Duration age) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, value)
                .httpOnly(true).secure(secure).sameSite("Strict").path(PATH).maxAge(age).build().toString());
    }
}
