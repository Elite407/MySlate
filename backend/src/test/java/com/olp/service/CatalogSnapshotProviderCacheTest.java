package com.olp.service;

import com.olp.config.CacheConfig;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.CourseRepository;
import com.olp.repository.LectureRepository;
import com.olp.repository.ReviewRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Verifies the catalog cache really short-circuits the database, and that TTL 0 turns it off. */
class CatalogSnapshotProviderCacheTest {

    @Configuration
    @EnableCaching
    static class TestContext {
        static long ttlSeconds = 30;

        @Bean CourseRepository courseRepository() { return Mockito.mock(CourseRepository.class); }
        @Bean LectureRepository lectureRepository() { return Mockito.mock(LectureRepository.class); }
        @Bean ReviewRepository reviewRepository() { return Mockito.mock(ReviewRepository.class); }
        @Bean CacheManager cacheManager() { return new CacheConfig().cacheManager(ttlSeconds); }
        @Bean CatalogSnapshotProvider provider(CourseRepository c, LectureRepository l, ReviewRepository r) {
            return new CatalogSnapshotProvider(c, l, r);
        }
    }

    private AnnotationConfigApplicationContext context(long ttl) {
        TestContext.ttlSeconds = ttl;
        return new AnnotationConfigApplicationContext(TestContext.class);
    }

    private Course published() {
        User instructor = new User("Ivy", "ivy@olp.com", "hash", "instructor", "active");
        instructor.setId(10);
        Course c = new Course(instructor, "Java", "desc", CourseStatus.PUBLISHED);
        c.setId(1);
        return c;
    }

    @Test
    void publishedCatalog_isServedFromCacheOnSecondCall() {
        try (AnnotationConfigApplicationContext ctx = context(30)) {
            CourseRepository courses = ctx.getBean(CourseRepository.class);
            when(courses.findAllByStatusWithInstructor(CourseStatus.PUBLISHED)).thenReturn(List.of(published()));
            CatalogSnapshotProvider provider = ctx.getBean(CatalogSnapshotProvider.class);

            assertEquals(1, provider.publishedCatalog().size());
            assertEquals(1, provider.publishedCatalog().size());

            verify(courses, times(1)).findAllByStatusWithInstructor(CourseStatus.PUBLISHED);
        }
    }

    @Test
    void courseSnapshot_isCachedPerCourseId() {
        try (AnnotationConfigApplicationContext ctx = context(30)) {
            CourseRepository courses = ctx.getBean(CourseRepository.class);
            when(courses.findByIdWithInstructor(1)).thenReturn(Optional.of(published()));
            CatalogSnapshotProvider provider = ctx.getBean(CatalogSnapshotProvider.class);

            provider.courseSnapshot(1);
            provider.courseSnapshot(1);

            verify(courses, times(1)).findByIdWithInstructor(1);
        }
    }

    @Test
    void courseSnapshot_notFoundIsNotCached() {
        try (AnnotationConfigApplicationContext ctx = context(30)) {
            CourseRepository courses = ctx.getBean(CourseRepository.class);
            when(courses.findByIdWithInstructor(99)).thenReturn(Optional.empty());
            CatalogSnapshotProvider provider = ctx.getBean(CatalogSnapshotProvider.class);

            assertThrows(ResourceNotFoundException.class, () -> provider.courseSnapshot(99));
            assertThrows(ResourceNotFoundException.class, () -> provider.courseSnapshot(99));

            verify(courses, times(2)).findByIdWithInstructor(99);
        }
    }

    @Test
    void zeroTtl_disablesCaching() {
        try (AnnotationConfigApplicationContext ctx = context(0)) {
            CourseRepository courses = ctx.getBean(CourseRepository.class);
            when(courses.findAllByStatusWithInstructor(any())).thenReturn(List.of(published()));
            CatalogSnapshotProvider provider = ctx.getBean(CatalogSnapshotProvider.class);

            provider.publishedCatalog();
            provider.publishedCatalog();

            verify(courses, times(2)).findAllByStatusWithInstructor(CourseStatus.PUBLISHED);
        }
    }
}
