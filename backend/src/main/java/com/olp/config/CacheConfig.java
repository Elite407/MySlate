package com.olp.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * In-memory cache for the public, user-independent part of the course catalog.
 * Entries expire after {@code app.cache.catalog-ttl-seconds} (default 30s) and are also
 * evicted explicitly by the services that change catalog data. A TTL of 0 disables caching.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String PUBLISHED_CATALOG = "publishedCatalog";
    public static final String COURSE_DETAIL = "courseDetail";

    @Bean
    public CacheManager cacheManager(
            @Value("${app.cache.catalog-ttl-seconds:30}") long ttlSeconds) {
        CaffeineCacheManager manager = new CaffeineCacheManager(PUBLISHED_CATALOG, COURSE_DETAIL);
        manager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(Math.max(0, ttlSeconds)))
                .maximumSize(1_000));
        return manager;
    }
}
