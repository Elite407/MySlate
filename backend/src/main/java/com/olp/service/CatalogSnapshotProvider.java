package com.olp.service;

import com.olp.config.CacheConfig;
import com.olp.dto.CourseInstructorResponse;
import com.olp.dto.CoursePricingResponse;
import com.olp.dto.LectureResponse;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.DiscountType;
import com.olp.entity.Lecture;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.CourseInstructorRepository;
import com.olp.repository.CourseRepository;
import com.olp.repository.InstructorProfileRepository;
import com.olp.repository.LectureRepository;
import com.olp.repository.ReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
    public record CatalogCourse(Integer id, String title, String description, String category, String status,
                                Integer instructorId, String instructorName, LocalDateTime createdAt,
                                int totalLectures, Double averageRating, int totalReviews,
                                BigDecimal price, BigDecimal finalPayableAmount, boolean free,
                                Integer enrollmentLimit, List<CourseInstructorResponse> instructors) {
    }

    /** One course for the detail page, with lectures pre-rendered both unmasked and masked. */
    public record CourseSnapshot(Integer id, String title, String description, String category, String status,
                                 boolean deleted, Integer instructorId, String instructorName, LocalDateTime createdAt,
                                 Double averageRating, int totalReviews,
                                 List<LectureResponse> fullLectures, List<LectureResponse> previewLectures,
                                 List<CourseInstructorResponse> instructors,
                                 BigDecimal price, DiscountType discountType, BigDecimal discountValue,
                                 LocalDateTime discountStartDate, LocalDateTime discountEndDate,
                                 BigDecimal discountAmount, BigDecimal discountedPrice,
                                 BigDecimal taxRate, BigDecimal taxAmount, BigDecimal finalPayableAmount,
                                 boolean free, Integer enrollmentLimit, boolean enrollmentLimitReached) {
    }

    private final CourseRepository courseRepository;
    private final LectureRepository lectureRepository;
    private final ReviewRepository reviewRepository;
    @Autowired(required = false)
    private CourseInstructorRepository courseInstructorRepository;
    @Autowired(required = false)
    private InstructorProfileRepository instructorProfileRepository;
    @Autowired(required = false)
    private CoursePricingService coursePricingService;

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

        Map<Integer, List<CourseInstructorResponse>> instructorsByCourse =
                (courseInstructorRepository != null || instructorProfileRepository != null)
                        ? CourseInstructorResponse.resolveInstructorsForCourses(
                                courses, courseInstructorRepository, instructorProfileRepository)
                        : Map.of();

        return courses.stream().map(c -> {
            ReviewRepository.CourseReviewStats stats = reviewStats.get(c.getId());
            BigDecimal basePrice = c.getPrice() != null ? c.getPrice() : BigDecimal.ZERO;
            BigDecimal finalPayable = basePrice;
            if (coursePricingService != null) {
                CoursePricingResponse pricing = coursePricingService.calculatePricing(c);
                if (pricing != null && pricing.getFinalPayableAmount() != null) {
                    finalPayable = pricing.getFinalPayableAmount();
                }
            }
            List<CourseInstructorResponse> instructors = instructorsByCourse.getOrDefault(c.getId(), List.of());
            return new CatalogCourse(
                    c.getId(),
                    c.getTitle(),
                    c.getDescription(),
                    c.getCategory() != null && !c.getCategory().isBlank() ? c.getCategory() : "General",
                    c.getStatus().name(),
                    c.getInstructor() != null ? c.getInstructor().getId() : null,
                    c.getInstructor() != null ? c.getInstructor().getName() : "Instructor",
                    c.getCreatedAt(),
                    lectureCounts.getOrDefault(c.getId(), 0L).intValue(),
                    stats != null ? stats.getAverage() : null,
                    stats != null ? (int) stats.getTotal() : 0,
                    basePrice,
                    finalPayable,
                    c.isFree(),
                    c.getEnrollmentLimit(),
                    List.copyOf(instructors)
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

        List<CourseInstructorResponse> instructors =
                (courseInstructorRepository != null || instructorProfileRepository != null)
                        ? CourseInstructorResponse.resolveInstructorsForCourse(
                                course, courseInstructorRepository, instructorProfileRepository)
                        : List.of();

        BigDecimal basePrice = course.getPrice() != null ? course.getPrice() : BigDecimal.ZERO;
        CoursePricingResponse pricing = coursePricingService != null ? coursePricingService.calculatePricing(course) : null;

        return new CourseSnapshot(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getCategory() != null && !course.getCategory().isBlank() ? course.getCategory() : "General",
                course.getStatus().name(),
                course.isDeleted(),
                course.getInstructor() != null ? course.getInstructor().getId() : null,
                course.getInstructor() != null ? course.getInstructor().getName() : "Instructor",
                course.getCreatedAt(),
                stats != null ? stats.getAverage() : null,
                stats != null ? (int) stats.getTotal() : 0,
                List.copyOf(full),
                List.copyOf(preview),
                List.copyOf(instructors),
                basePrice,
                course.getDiscountType(),
                course.getDiscountValue(),
                course.getDiscountStartDate(),
                course.getDiscountEndDate(),
                pricing != null ? pricing.getDiscountAmount() : BigDecimal.ZERO,
                pricing != null ? pricing.getDiscountedPrice() : basePrice,
                pricing != null ? pricing.getTaxRate() : new BigDecimal("0.18"),
                pricing != null ? pricing.getTaxAmount() : BigDecimal.ZERO,
                pricing != null ? pricing.getFinalPayableAmount() : basePrice,
                course.isFree(),
                course.getEnrollmentLimit(),
                pricing != null && pricing.isEnrollmentLimitReached()
        );
    }
}
