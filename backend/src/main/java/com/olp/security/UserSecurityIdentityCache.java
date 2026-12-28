package com.olp.security;

import com.olp.entity.User;
import com.olp.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * High-performance, short-TTL cache for user security identity lookups.
 * Eliminates redundant database roundtrips on every authenticated request
 * in JwtAuthenticationFilter while guaranteeing security consistency via
 * explicit invalidation on user mutations (role change, suspension, deletion).
 */
@Service
public class UserSecurityIdentityCache {

    private static final Logger log = LoggerFactory.getLogger(UserSecurityIdentityCache.class);

    private final UserRepository userRepository;
    private final ConcurrentMap<Integer, CachedUserEntry> cache = new ConcurrentHashMap<>();
    /** Goes up on every invalidation, so a read that was already under way knows its answer may be out of date. */
    private final AtomicLong invalidations = new AtomicLong();

    private long ttlMillis = 180_000L; // default 3 minutes
    private int maxCapacity = 10_000;

    @Autowired
    public UserSecurityIdentityCache(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public UserSecurityIdentityCache(UserRepository userRepository, long ttlMillis, int maxCapacity) {
        this.userRepository = userRepository;
        this.ttlMillis = ttlMillis;
        this.maxCapacity = maxCapacity;
    }

    @Value("${app.auth.cache-ttl-seconds:180}")
    public void setTtlSeconds(long ttlSeconds) {
        if (ttlSeconds > 0) {
            this.ttlMillis = ttlSeconds * 1000L;
        }
    }

    @Value("${app.auth.cache-max-capacity:10000}")
    public void setMaxCapacity(int maxCapacity) {
        if (maxCapacity > 0) {
            this.maxCapacity = maxCapacity;
        }
    }

    /**
     * Resolves the user identity by userId, serving from cache if fresh,
     * or querying the database and storing with short TTL.
     */
    public Optional<User> getUserById(Integer userId) {
        if (userId == null) {
            return Optional.empty();
        }

        Instant now = Instant.now();
        CachedUserEntry entry = cache.get(userId);

        if (entry != null && !entry.isExpired(now)) {
            return Optional.ofNullable(entry.user()).map(UserSecurityIdentityCache::copyOf);
        }

        // Cache miss or expired: fetch from repository
        long before = invalidations.get();
        Optional<User> userOpt = userRepository.findById(userId);

        if (cache.size() >= maxCapacity) {
            evictExpired(now);
            if (cache.size() >= maxCapacity) {
                // If still saturated, clear to prevent unbounded memory growth
                cache.clear();
            }
        }

        CachedUserEntry loaded = new CachedUserEntry(userOpt.map(UserSecurityIdentityCache::copyOf).orElse(null), now.plusMillis(ttlMillis));
        cache.put(userId, loaded);
        // Checked after storing: an invalidation either happened before this and is seen here, or removes the entry itself.
        if (invalidations.get() != before) cache.remove(userId, loaded);
        return userOpt;
    }

    /**
     * Evicts the cached entry for the given user ID.
     * Must be invoked whenever user role, account status, or credentials change.
     */
    public void invalidate(Integer userId) {
        if (userId == null) return;
        remove(userId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // Until the change is committed, another request can still read and store the old row.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    remove(userId);
                }
            });
        }
    }

    private void remove(Integer userId) {
        invalidations.incrementAndGet();
        cache.remove(userId);
        log.debug("[UserCache] Invalidated cache for userId: {}", userId);
    }

    /** Requests never share one changeable object. */
    private static User copyOf(User user) {
        User copy = new User();
        BeanUtils.copyProperties(user, copy);
        copy.setPhoneVerified(user.isPhoneVerified()); // Setting the number clears this.
        return copy;
    }

    /**
     * Evicts all entries in the cache.
     */
    public void invalidateAll() {
        invalidations.incrementAndGet();
        cache.clear();
        log.debug("[UserCache] Flushed all user identity entries.");
    }

    /**
     * Updates or warms the cache entry with an already loaded user instance.
     */
    public void put(User user) {
        if (user != null && user.getId() != null) {
            cache.put(user.getId(), new CachedUserEntry(copyOf(user), Instant.now().plusMillis(ttlMillis)));
        }
    }

    public int size() {
        return cache.size();
    }

    private void evictExpired(Instant now) {
        cache.entrySet().removeIf(e -> e.getValue().isExpired(now));
    }

    private record CachedUserEntry(User user, Instant expiresAt) {
        boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }
}
