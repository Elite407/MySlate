package com.olp.service;

import com.olp.config.CacheConfig;
import com.olp.dto.LectureResponse;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.Lecture;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.CourseRepository;
import com.olp.repository.LectureRepository;
import com.olp.repository.ReviewRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the public, user-independent part of the course catalog and caches it in memory.
 * Per-user data (enrolled / bookmarked / content access) is layered on top by
 * {@link CourseCatalogService}, so one cache entry serves every visitor.
 * Cache entries hold only immutable value objects, never JPA entities.
 */
@Component
public class CatalogSnapshotProvider {

    /** One published course with its aggregate stats. {@code averageRating} is null when unreviewed. */
    public record CatalogCourse(Integer id, String title, String description, String status,
                                Integer instructorId, String instructorName, LocalDateTime createdAt,
                                int totalLectures, Double averageRating, int totalReviews) {
    }

    /** One course for the detail page, with lectures pre-rendered both unmasked and masked. */
    public record CourseSnapshot(Integer id, String title, String description, String status,
                                 Integer instructorId, String instructorName, LocalDateTime createdAt,
                                 Double averageRating, int totalReviews,
                                 List<LectureResponse> fullLectures, List<LectureResponse> previewLectures) {
    }

    private final CourseRepository courseRepository;
    private final LectureRepository lectureRepository;
    private final ReviewRepository reviewRepository;

    public CatalogSnapshotProvider(CourseRepository courseRepository,
                                   LectureRepository lectureRepository,
                                   ReviewRepository reviewRepository) {
        this.courseRepository = courseRepository;
        this.lectureRepository = lectureRepository;
        this.reviewRepository = reviewRepository;
    }

    /** All published courses with lecture counts and review stats: three queries total. */
    // sync = true: concurrent callers on a cold/expired entry wait for one load instead of stampeding the DB
    @Cacheable(value = CacheConfig.PUBLISHED_CATALOG, sync = true)
    @Transactional(readOnly = true)
    public List<CatalogCourse> publishedCatalog() {
        List<Course> courses = courseRepository.findAllByStatusWithInstructor(CourseStatus.PUBLISHED);
        if (courses.isEmpty()) {
            return List.of();
        }

        List<Integer> courseIds = courses.stream().map(Course::getId).toList();

        Map<Integer, Long> lectureCounts = new HashMap<>();
        lectureRepository.countByCourseIds(courseIds)
                .forEach(row -> lectureCounts.put(row.getCourseId(), row.getTotal()));

        Map<Integer, ReviewRepository.CourseReviewStats> reviewStats = new HashMap<>();
        reviewRepository.findCourseReviewStatsByCourseIds(courseIds)
                .forEach(row -> reviewStats.put(row.getCourseId(), row));

        return courses.stream().map(c -> {
            ReviewRepository.CourseReviewStats stats = reviewStats.get(c.getId());
            return new CatalogCourse(
                    c.getId(),
                    c.getTitle(),
                    c.getDescription(),
                    c.getStatus().name(),
                    c.getInstructor() != null ? c.getInstructor().getId() : null,
                    c.getInstructor() != null ? c.getInstructor().getName() : "Instructor",
                    c.getCreatedAt(),
                    lectureCounts.getOrDefault(c.getId(), 0L).intValue(),
                    stats != null ? stats.getAverage() : null,
                    stats != null ? (int) stats.getTotal() : 0
            );
        }).toList();
    }

    /** One course for the detail page. Not-found is thrown, so it is never cached. */
    @Cacheable(value = CacheConfig.COURSE_DETAIL, key = "#courseId", sync = true)
    @Transactional(readOnly = true)
    public CourseSnapshot courseSnapshot(Integer courseId) {
        Course course = courseRepository.findByIdWithInstructor(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        List<Lecture> lectures = lectureRepository.findByCourseIdOrderByOrderIndexAsc(courseId);
        List<LectureResponse> full = lectures.stream().map(LectureResponse::fromEntity).toList();
        List<LectureResponse> preview = lectures.stream().map(LectureResponse::previewOf).toList();

        ReviewRepository.CourseReviewStats stats =
                reviewRepository.findCourseReviewStatsByCourseIds(List.of(courseId)).stream().findFirst().orElse(null);

        return new CourseSnapshot(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getStatus().name(),
                course.getInstructor() != null ? course.getInstructor().getId() : null,
                course.getInstructor() != null ? course.getInstructor().getName() : "Instructor",
                course.getCreatedAt(),
                stats != null ? stats.getAverage() : null,
                stats != null ? (int) stats.getTotal() : 0,
                full,
                preview
        );
    }
}
