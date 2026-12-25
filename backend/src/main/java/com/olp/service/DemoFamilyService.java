package com.olp.service;

import com.olp.dto.AuthResponse;
import com.olp.dto.UserResponse;
import com.olp.entity.User;
import com.olp.repository.UserRepository;
import com.olp.security.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * An optional, ready-made family for trying MySlate without signing up (DEMO_DATA_ENABLED=true).
 * Rebuilt on every start. Visitors share it, so nothing in it can be renamed, added or deleted.
 */
@Service
public class DemoFamilyService implements ApplicationRunner {

    public static final String EMAIL = "demo.parent@myslate.example";
    private static final Logger log = LoggerFactory.getLogger(DemoFamilyService.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final boolean enabled;
    private final String password;

    public DemoFamilyService(JdbcTemplate jdbc, TransactionTemplate tx, UserRepository users,
                             PasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                             @Value("${app.demo.enabled:${DEMO_DATA_ENABLED:false}}") boolean enabled,
                             @Value("${app.demo.password:${DEMO_PASSWORD:}}") String password) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.enabled = enabled;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) return;
        String sql = new ClassPathResource("db/demo/demo-family.sql").getContentAsString(StandardCharsets.UTF_8);
        // Without DEMO_PASSWORD the account is reachable only through the "Try the demo" button.
        String hash = passwordEncoder.encode(password == null || password.isBlank() ? UUID.randomUUID().toString() : password);
        tx.executeWithoutResult(status -> {
            jdbc.execute(sql);
            jdbc.update("UPDATE users SET password_hash = ? WHERE email = ?", hash, EMAIL);
        });
        log.info("Demo family is ready");
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isDemo(User user) {
        return user != null && EMAIL.equalsIgnoreCase(user.getEmail());
    }

    public void refuseChanges(User user) {
        if (isDemo(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "This is the shared demo family, so it can’t be changed. Create a free account to set up your own.");
        }
    }

    public AuthResponse signIn() {
        if (!enabled) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The demo is not available.");
        }
        User demo = users.findByEmail(EMAIL).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The demo is still being prepared. Please try again shortly."));
        return new AuthResponse("Welcome to the demo family", jwtUtil.generateToken(demo.getId(), demo.getRole()),
                new UserResponse(demo.getId(), demo.getName(), demo.getEmail(), demo.getRole(), demo.getAccountStatus()));
    }
}
