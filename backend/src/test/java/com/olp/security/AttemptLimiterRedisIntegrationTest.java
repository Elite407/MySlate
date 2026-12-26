package com.olp.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the counting script on a real Redis. The limiter quietly counts in memory when Redis fails, so a
 * broken script would otherwise go unnoticed.
 */
@EnabledIfEnvironmentVariable(named = "TEST_REDIS_PORT", matches = "\\d+")
class AttemptLimiterRedisIntegrationTest {

    private static final AttemptLimiter.Rule RULE = new AttemptLimiter.Rule("test:attempts:", 3, 1_000L);

    private final String who = UUID.randomUUID().toString();
    private LettuceConnectionFactory connection;
    private StringRedisTemplate redis;

    @BeforeEach
    void connect() {
        connection = new LettuceConnectionFactory("localhost", Integer.parseInt(System.getenv("TEST_REDIS_PORT")));
        connection.afterPropertiesSet();
        connection.start();
        redis = new StringRedisTemplate(connection);
    }

    @AfterEach
    void disconnect() {
        connection.destroy();
    }

    @Test
    void twoServersShareOneLimitAndItOpensAgain() throws Exception {
        AttemptLimiter one = new AttemptLimiter(redis);
        AttemptLimiter two = new AttemptLimiter(redis);
        assertTrue(one.allow(RULE, who));
        assertTrue(two.allow(RULE, who));
        assertTrue(one.allow(RULE, who));
        assertFalse(two.allow(RULE, who));
        assertEquals(3, redis.opsForZSet().zCard("test:attempts:" + who), "refused attempts are not stored");
        assertTrue(redis.getExpire("test:attempts:" + who, java.util.concurrent.TimeUnit.MILLISECONDS) > 0, "cleans itself up");

        Thread.sleep(1_100);
        assertTrue(two.allow(RULE, who));
        two.reset(RULE, who);
        assertFalse(redis.hasKey("test:attempts:" + who));
    }
}
