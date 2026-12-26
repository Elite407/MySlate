package com.olp.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Allows a number of attempts in any stretch of time, not per clock minute, so a burst across a minute's edge
 * cannot get double the limit. Counted in Redis when it is reachable, otherwise in this server's memory.
 */
@Component
public class AttemptLimiter {

    /** Refused attempts are not counted, so waiting always works. */
    public record Rule(String prefix, int limit, long windowMs, RedisScript<Long> script) {
        public Rule(String prefix, int limit, long windowMs) {
            this(prefix, limit, windowMs, new DefaultRedisScript<>(
                    "local t=redis.call('TIME'); local now=t[1]*1000000+t[2]; "
                            + "redis.call('ZREMRANGEBYSCORE',KEYS[1],0,now-" + windowMs * 1000 + "); "
                            + "local n=redis.call('ZCARD',KEYS[1]); if n>=" + limit + " then return n+1 end; "
                            + "redis.call('ZADD',KEYS[1],now,string.format('%.0f',now)..':'..n); "
                            + "redis.call('PEXPIRE',KEYS[1]," + windowMs + "); return n+1", Long.class));
        }
    }

    private static final Logger log = LoggerFactory.getLogger(AttemptLimiter.class);
    private static final int MAX_LOCAL_KEYS = 10_000;

    private final StringRedisTemplate redis;
    private final LongSupplier clock;
    private final ConcurrentHashMap<String, Attempts> local = new ConcurrentHashMap<>();

    private record Attempts(ArrayDeque<Long> times, long windowMs) {}

    @org.springframework.beans.factory.annotation.Autowired
    public AttemptLimiter(StringRedisTemplate redis) {
        this(redis, System::currentTimeMillis);
    }

    public AttemptLimiter(StringRedisTemplate redis, LongSupplier clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** Counts this attempt and says whether it may go ahead. */
    public boolean allow(Rule rule, String who) {
        String key = rule.prefix() + who;
        if (redis != null) {
            try {
                Long count = redis.execute(rule.script(), List.of(key));
                return count != null && count <= rule.limit();
            } catch (Exception ex) {
                log.warn("Redis unavailable for auth rate limiting; falling back to in-memory counter: {}", ex.getMessage());
            }
        }
        return allowLocally(rule, key);
    }

    /** Forgets earlier attempts, for example after a correct password. */
    public void reset(Rule rule, String who) {
        String key = rule.prefix() + who;
        local.remove(key);
        if (redis == null) return;
        try {
            redis.delete(key);
        } catch (Exception ex) {
            log.warn("Redis unavailable for auth rate limiting: {}", ex.getMessage());
        }
    }

    private boolean allowLocally(Rule rule, String key) {
        long now = clock.getAsLong();
        if (local.size() > MAX_LOCAL_KEYS) {
            local.values().removeIf(a -> {
                synchronized (a) { return a.times().isEmpty() || now - a.times().peekLast() >= a.windowMs(); }
            });
        }
        Attempts attempts = local.computeIfAbsent(key, k -> new Attempts(new ArrayDeque<>(), rule.windowMs()));
        synchronized (attempts) {
            ArrayDeque<Long> times = attempts.times();
            while (!times.isEmpty() && now - times.peekFirst() >= rule.windowMs()) times.pollFirst();
            if (times.size() >= rule.limit()) return false;
            times.addLast(now);
            return true;
        }
    }
}
