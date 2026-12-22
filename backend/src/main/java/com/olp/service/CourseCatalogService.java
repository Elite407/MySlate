package com.olp.service;

import com.olp.dto.CertificateResponse;
import com.olp.dto.CourseDetailResponse;
import com.olp.dto.CourseInstructorResponse;
import com.olp.dto.CoursePricingResponse;
import com.olp.dto.EnrollmentResponse;
import com.olp.dto.LectureResponse;
import com.olp.dto.PublicCourseResponse;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.Enrollment;
import com.olp.entity.Lecture;
import com.olp.entity.User;
import com.olp.exception.InvalidCredentialsException;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class CourseCatalogService {

    private static final Logger logger = LoggerFactory.getLogger(CourseCatalogService.class);

    private final CourseRepository courseRepository;
    private final LectureRepository lectureRepository;
    private final ReviewRepository reviewRepository;
    private final BookmarkRepository bookmarkRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final CourseInstructorRepository courseInstructorRepository;
    private final InstructorProfileRepository instructorProfileRepository;
    private final CoursePricingService coursePricingService;
    private final CertificateRepository certificateRepository;
    @Autowired(required = false)
    private PaymentRepository paymentRepository;
    @Autowired(required = false)
    private CatalogSnapshotProvider catalogSnapshotProvider;

    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                ReviewRepository reviewRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository) {
        this(courseRepository, lectureRepository, reviewRepository, bookmarkRepository,
                enrollmentRepository, userRepository, null, null, null, null);
    }

    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                ReviewRepository reviewRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository,
                                CourseInstructorRepository courseInstructorRepository) {
        this(courseRepository, lectureRepository, reviewRepository, bookmarkRepository,
                enrollmentRepository, userRepository, courseInstructorRepository, null, null, null);
    }

    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                ReviewRepository reviewRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository,
                                CourseInstructorRepository courseInstructorRepository,
                                InstructorProfileRepository instructorProfileRepository) {
        this(courseRepository, lectureRepository, reviewRepository, bookmarkRepository,
                enrollmentRepository, userRepository, courseInstructorRepository, instructorProfileRepository, null, null);
    }

    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                ReviewRepository reviewRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository,
                                CourseInstructorRepository courseInstructorRepository,
                                InstructorProfileRepository instructorProfileRepository,
                                CoursePricingService coursePricingService) {
        this(courseRepository, lectureRepository, reviewRepository, bookmarkRepository,
                enrollmentRepository, userRepository, courseInstructorRepository, instructorProfileRepository, coursePricingService, null);
    }

    @Autowired
    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                ReviewRepository reviewRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository,
                                @Autowired(required = false) CourseInstructorRepository courseInstructorRepository,
                                @Autowired(required = false) InstructorProfileRepository instructorProfileRepository,
                                @Autowired(required = false) CoursePricingService coursePricingService,
                                @Autowired(required = false) CertificateRepository certificateRepository) {
        this.courseRepository = courseRepository;
        this.lectureRepository = lectureRepository;
        this.reviewRepository = reviewRepository;
        this.bookmarkRepository = bookmarkRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.courseInstructorRepository = courseInstructorRepository;
        this.instructorProfileRepository = instructorProfileRepository;
        this.coursePricingService = coursePricingService;
        this.certificateRepository = certificateRepository;
    }

    /**
     * Resolves the current User entity from Authentication if available, or null for anonymous users.
     */
    public User resolveUserOptional(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() ||
                "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }

        Object principal = authentication.getPrincipal();
        if (principal instanceof User user) {
            return user;
        }

        String email = authentication.getName();
        return userRepository.findByEmail(email).orElse(null);
    }

    /**
     * Resolves authenticated User or throws InvalidCredentialsException.
     */
    public User resolveUser(Authentication authentication) {
        User user = resolveUserOptional(authentication);
        if (user == null) {
            throw new InvalidCredentialsException("User is not authenticated");
        }
        return user;
    }

    private record ReviewStats(int count, Double avgRating) {}

    /**
     * Public course catalog - returns all published courses matching optional search & filters.
     */
    @Transactional(readOnly = true)
    public List<PublicCourseResponse> getPublishedCourses(String search, User currentUser) {
        return getPublishedCourses(search, null, null, null, null, currentUser);
    }

    /**
     * Public course catalog - served from the cached catalog snapshot when available,
     * with per-user enrollment/bookmark state layered on top and optional filtering/sorting.
     */
    @Transactional(readOnly = true)
    public List<PublicCourseResponse> getPublishedCourses(
            String search,
            String category,
            Boolean freeOnly,
            Double minRating,
            String sort,
            User currentUser) {
        String normalizedSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        String normalizedCategory = (category != null && !category.trim().isEmpty() && !"all".equalsIgnoreCase(category.trim()))
                ? category.trim() : null;
        String needle = normalizedSearch != null ? normalizedSearch.toLowerCase() : null;

        List<PublicCourseResponse> items;
        if (catalogSnapshotProvider != null) {
            List<CatalogSnapshotProvider.CatalogCourse> cached = catalogSnapshotProvider.publishedCatalog();
            List<CatalogSnapshotProvider.CatalogCourse> filtered = (cached == null ? List.<CatalogSnapshotProvider.CatalogCourse>of() : cached).stream()
                    .filter(c -> needle == null
                            || (c.title() != null && c.title().toLowerCase().contains(needle))
                            || (c.description() != null && c.description().toLowerCase().contains(needle))
                            || (c.category() != null && c.category().toLowerCase().contains(needle)))
                    .filter(c -> matchesCourseFilters(c.category(), c.free(), c.finalPayableAmount(), c.averageRating(),
                            normalizedCategory, freeOnly, minRating))
                    .toList();

            List<Integer> matchedIds = filtered.stream().map(CatalogSnapshotProvider.CatalogCourse::id).filter(Objects::nonNull).toList();
            Integer currentUserId = currentUser != null ? currentUser.getId() : null;
            Set<Integer> enrolledIds = new HashSet<>();
            Set<Integer> bookmarkedIds = new HashSet<>();
            if (currentUserId != null && !matchedIds.isEmpty()) {
                if (enrollmentRepository != null) {
                    try {
                        Set<Integer> enrolled = enrollmentRepository.findEnrolledCourseIds(currentUserId, matchedIds);
                        if (enrolled != null) enrolledIds.addAll(enrolled);
                    } catch (Exception ex) {
                        logger.debug("Skipping enrolled-course enrichment for user {}: {}", currentUserId, ex.getMessage());
                    }
                }
                if (bookmarkRepository != null) {
                    try {
                        Set<Integer> bookmarked = bookmarkRepository.findBookmarkedCourseIds(currentUserId, matchedIds);
                        if (bookmarked != null) bookmarkedIds.addAll(bookmarked);
                    } catch (Exception ex) {
                        logger.debug("Skipping bookmark enrichment for user {}: {}", currentUserId, ex.getMessage());
                    }
                }
            }

            items = filtered.stream().map(c -> {
                Double roundedRating = c.averageRating() != null ? Math.round(c.averageRating() * 10.0) / 10.0 : null;
                boolean enrolled = currentUserId != null && enrolledIds.contains(c.id());
                boolean bookmarked = currentUserId != null && bookmarkedIds.contains(c.id());
                PublicCourseResponse item = new PublicCourseResponse(
                        c.id(),
                        c.title(),
                        c.description(),
                        c.status(),
                        c.instructorId(),
                        c.instructorName(),
                        c.createdAt(),
                        c.totalLectures(),
                        roundedRating,
                        c.totalReviews(),
                        enrolled,
                        bookmarked
                );
                item.setCategory(c.category() != null ? c.category() : "General");
                item.setInstructors(c.instructors() != null ? c.instructors() : List.of());
                item.setPrice(c.price() != null ? c.price() : BigDecimal.ZERO);
                item.setFree(c.free());
                item.setEnrollmentLimit(c.enrollmentLimit());
                item.setFinalPayableAmount(c.finalPayableAmount() != null ? c.finalPayableAmount() : item.getPrice());
                return item;
            }).toList();
        } else {
            List<Course> courses = courseRepository.findPublishedCourses(normalizedSearch);
            items = mapToPublicCourseResponses(courses != null ? courses : List.of(), currentUser).stream()
                    .filter(c -> matchesCourseFilters(c.getCategory(), c.isFree(), c.getFinalPayableAmount(), c.getAverageRating(),
                            normalizedCategory, freeOnly, minRating))
                    .toList();
        }

        return sortCatalogItems(items, sort);
    }

    private boolean matchesCourseFilters(
            String itemCategory,
            boolean itemFree,
            BigDecimal finalPayableAmount,
            Double avgRating,
            String categoryFilter,
            Boolean freeOnly,
            Double minRating) {
        if (categoryFilter != null) {
            String cat = itemCategory != null ? itemCategory : "General";
            if (!cat.equalsIgnoreCase(categoryFilter)) {
                return false;
            }
        }
        if (Boolean.TRUE.equals(freeOnly)) {
            boolean effectivelyFree = itemFree || (finalPayableAmount != null && finalPayableAmount.compareTo(BigDecimal.ZERO) == 0);
            if (!effectivelyFree) {
                return false;
            }
        }
        if (minRating != null) {
            if (avgRating == null) {
                return false;
            }
            double rounded = Math.round(avgRating * 10.0) / 10.0;
            if (rounded < minRating) {
                return false;
            }
        }
        return true;
    }

    private List<PublicCourseResponse> sortCatalogItems(List<PublicCourseResponse> items, String sort) {
        if (items == null || items.size() <= 1 || sort == null || sort.isBlank()) {
            return items;
        }
        Comparator<PublicCourseResponse> comparator = switch (sort.trim().toLowerCase()) {
            case "rating" -> Comparator.comparing(
                    (PublicCourseResponse c) -> c.getAverageRating() != null ? c.getAverageRating() : -1.0,
                    Comparator.reverseOrder()
            ).thenComparing(PublicCourseResponse::getTotalReviews, Comparator.reverseOrder());
            case "price_asc" -> Comparator.comparing(
                    c -> c.isFree() ? BigDecimal.ZERO : (c.getFinalPayableAmount() != null ? c.getFinalPayableAmount() : c.getPrice())
            );
            case "price_desc" -> Comparator.comparing(
                    (PublicCourseResponse c) -> c.isFree() ? BigDecimal.ZERO : (c.getFinalPayableAmount() != null ? c.getFinalPayableAmount() : c.getPrice()),
                    Comparator.reverseOrder()
            );
            case "newest" -> Comparator.comparing(
                    PublicCourseResponse::getCreatedAt,
                    Comparator.nullsLast(Comparator.reverseOrder())
            );
            case "lectures" -> Comparator.comparingInt(PublicCourseResponse::getTotalLectures).reversed();
            default -> null;
        };
        if (comparator == null) {
            return items;
        }
        return items.stream().sorted(comparator).toList();
    }

    /**
     * Paginated public course catalog with SQL-level pagination and batch-resolved associations.
     */
    @Transactional(readOnly = true)
    public Page<PublicCourseResponse> getPublishedCourses(String search, User currentUser, Pageable pageable) {
        String normalizedSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        Page<Course> page = courseRepository.findPublishedCourses(normalizedSearch, pageable);
        List<PublicCourseResponse> responses = mapToPublicCourseResponses(page.getContent(), currentUser);
        return new PageImpl<>(responses, pageable, page.getTotalElements());
    }

    /**
     * Efficiently maps a list of Course entities to PublicCourseResponse DTOs in constant queries,
     * batch-resolving lecture counts, review stats, enrollment flags, bookmark flags, and instructors.
     */
    public List<PublicCourseResponse> mapToPublicCourseResponses(List<Course> courses, User currentUser) {
        if (courses == null || courses.isEmpty()) {
            return List.of();
        }

        List<Integer> courseIds = courses.stream()
                .map(Course::getId)
                .filter(id -> id != null)
                .toList();

        Integer currentUserId = currentUser != null ? currentUser.getId() : null;

        Map<Integer, Integer> lectureCounts = new HashMap<>();
        Map<Integer, ReviewStats> reviewStats = new HashMap<>();
        Set<Integer> enrolledCourseIds = new HashSet<>();
        Set<Integer> bookmarkedCourseIds = new HashSet<>();

        if (!courseIds.isEmpty()) {
            if (lectureRepository != null) {
                try {
                    List<Object[]> rows = lectureRepository.countLecturesByCourseIds(courseIds);
                    if (rows != null) {
                        for (Object[] row : rows) {
                            if (row != null && row.length >= 2 && row[0] instanceof Integer cId && row[1] instanceof Number num) {
                                lectureCounts.put(cId, num.intValue());
                            }
                        }
                    }
                } catch (Exception ex) {
                    logger.debug("Skipping lecture-count enrichment: {}", ex.getMessage());
                }
            }

            if (reviewRepository != null) {
                try {
                    List<Object[]> rows = reviewRepository.findReviewStatsByCourseIds(courseIds);
                    if (rows != null) {
                        for (Object[] row : rows) {
                            if (row != null && row.length >= 3 && row[0] instanceof Integer cId) {
                                int count = row[1] instanceof Number num ? num.intValue() : 0;
                                Double avg = row[2] instanceof Number num ? num.doubleValue() : null;
                                reviewStats.put(cId, new ReviewStats(count, avg));
                            }
                        }
                    }
                } catch (Exception ex) {
                    logger.debug("Skipping review-stats enrichment: {}", ex.getMessage());
                }
            }

            if (currentUserId != null) {
                if (enrollmentRepository != null) {
                    try {
                        Set<Integer> enrolled = enrollmentRepository.findEnrolledCourseIds(currentUserId, courseIds);
                        if (enrolled != null) {
                            enrolledCourseIds.addAll(enrolled);
                        }
                    } catch (Exception ex) {
                        logger.debug("Skipping enrolled-course lookup for user {}: {}", currentUserId, ex.getMessage());
                    }
                }
                if (bookmarkRepository != null) {
                    try {
                        Set<Integer> bookmarked = bookmarkRepository.findBookmarkedCourseIds(currentUserId, courseIds);
                        if (bookmarked != null) {
                            bookmarkedCourseIds.addAll(bookmarked);
                        }
                    } catch (Exception ex) {
                        logger.debug("Skipping bookmark lookup for user {}: {}", currentUserId, ex.getMessage());
                    }
                }
            }
        }

        Map<Integer, List<CourseInstructorResponse>> instructorsByCourse =
                CourseInstructorResponse.resolveInstructorsForCourses(
                        courses, courseInstructorRepository, instructorProfileRepository);

        return courses.stream().map(c -> {
            int totalLectures = lectureCounts.getOrDefault(c.getId(), 0);
            ReviewStats stats = reviewStats.get(c.getId());
            int totalReviews = stats != null ? stats.count : 0;
            Double avgRating = stats != null ? stats.avgRating : null;
            boolean enrolled = currentUserId != null && enrolledCourseIds.contains(c.getId());
            boolean bookmarked = currentUserId != null && bookmarkedCourseIds.contains(c.getId());

            PublicCourseResponse item = new PublicCourseResponse(
                    c.getId(),
                    c.getTitle(),
                    c.getDescription(),
                    c.getStatus() != null ? c.getStatus().name() : null,
                    c.getInstructor() != null ? c.getInstructor().getId() : null,
                    c.getInstructor() != null ? c.getInstructor().getName() : "Instructor",
                    c.getCreatedAt(),
                    totalLectures,
                    avgRating != null ? Math.round(avgRating * 10.0) / 10.0 : null,
                    totalReviews,
                    enrolled,
                    bookmarked
            );
            item.setCategory(c.getCategory() != null && !c.getCategory().isBlank() ? c.getCategory() : "General");

            List<CourseInstructorResponse> instructors = instructorsByCourse != null
                    ? instructorsByCourse.get(c.getId())
                    : null;
            if (instructors != null) {
                item.setInstructors(instructors);
            } else {
                item.setInstructors(CourseInstructorResponse.resolveInstructorsForCourse(
                        c, courseInstructorRepository, instructorProfileRepository));
            }

            item.setPrice(c.getPrice() != null ? c.getPrice() : BigDecimal.ZERO);
            item.setFree(c.isFree());
            item.setEnrollmentLimit(c.getEnrollmentLimit());
            if (coursePricingService != null) {
                CoursePricingResponse pr = coursePricingService.calculatePricing(c);
                if (pr != null) {
                    item.setFinalPayableAmount(pr.getFinalPayableAmount());
                }
            }
            return item;
        }).toList();
    }

    /**
     * Course details with lecture curriculum and review info.
     */
    @Transactional(readOnly = true)
    public CourseDetailResponse getCourseDetail(Integer courseId, User currentUser) {
        if (catalogSnapshotProvider != null) {
            CatalogSnapshotProvider.CourseSnapshot snap = catalogSnapshotProvider.courseSnapshot(courseId);
            if (snap.deleted()) {
                throw new AccessDeniedException("Access denied: this course has been deleted");
            }
            if (CourseStatus.PUBLISHED.name().equals(snap.status())) {
                Integer currentUserId = currentUser != null ? currentUser.getId() : null;
                boolean enrolled = currentUserId != null &&
                        enrollmentRepository != null &&
                        enrollmentRepository.existsByStudentIdAndCourseId(currentUserId, courseId);
                boolean bookmarked = currentUserId != null &&
                        bookmarkRepository != null &&
                        bookmarkRepository.existsByStudentIdAndCourseId(currentUserId, courseId);
                boolean isAdmin = currentUser != null && "admin".equalsIgnoreCase(currentUser.getRole());
                boolean isPrimaryInstructor = currentUserId != null && Objects.equals(snap.instructorId(), currentUserId);
                boolean isCoInstructor = currentUserId != null && courseInstructorRepository != null &&
                        courseInstructorRepository.existsByCourseIdAndInstructorId(courseId, currentUserId);
                boolean canViewContent = isAdmin || isPrimaryInstructor || isCoInstructor || enrolled;
                List<LectureResponse> lectures = canViewContent ? snap.fullLectures() : snap.previewLectures();
                Double roundedAvg = snap.averageRating() != null ? Math.round(snap.averageRating() * 10.0) / 10.0 : null;
                CourseDetailResponse detail = new CourseDetailResponse(
                        snap.id(),
                        snap.title(),
                        snap.description(),
                        snap.status(),
                        snap.instructorId(),
                        snap.instructorName(),
                        snap.createdAt(),
                        lectures.size(),
                        roundedAvg,
                        snap.totalReviews(),
                        enrolled,
                        bookmarked,
                        lectures
                );
                detail.setCategory(snap.category());
                detail.setInstructors(snap.instructors());
                detail.setPrice(snap.price());
                detail.setFree(snap.free());
                detail.setDiscountType(snap.discountType());
                detail.setDiscountValue(snap.discountValue());
                detail.setDiscountStartDate(snap.discountStartDate());
                detail.setDiscountEndDate(snap.discountEndDate());
                detail.setEnrollmentLimit(snap.enrollmentLimit());
                detail.setDiscountAmount(snap.discountAmount());
                detail.setDiscountedPrice(snap.discountedPrice());
                detail.setTaxRate(snap.taxRate());
                detail.setTaxAmount(snap.taxAmount());
                detail.setFinalPayableAmount(snap.finalPayableAmount());
                detail.setEnrollmentLimitReached(snap.enrollmentLimitReached());
                return detail;
            }
        }

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        verifyCourseVisibleToUser(course, currentUser);

        Integer currentUserId = currentUser != null ? currentUser.getId() : null;

        List<Lecture> lectures = lectureRepository.findByCourseIdOrderByOrderIndexAsc(courseId);
        boolean canViewContent = canViewContent(course, currentUser);
        List<LectureResponse> lectureResponses = lectures.stream()
                .map(l -> canViewContent ? LectureResponse.fromEntity(l) : LectureResponse.previewOf(l))
                .toList();

        Double avgRating = reviewRepository.findAverageRatingByCourseId(courseId);
        long reviewCount = reviewRepository.countByCourseId(courseId);
        int totalReviews = (int) reviewCount;
        if (totalReviews == 0 && reviewRepository != null) {
            List<com.olp.entity.Review> reviews = reviewRepository.findByCourseIdOrderByCreatedAtDesc(courseId);
            if (reviews != null && !reviews.isEmpty()) {
                totalReviews = reviews.size();
            }
        }
        boolean enrolled = currentUserId != null &&
                enrollmentRepository.existsByStudentIdAndCourseId(currentUserId, courseId);
        boolean bookmarked = currentUserId != null &&
                bookmarkRepository.existsByStudentIdAndCourseId(currentUserId, courseId);

        CourseDetailResponse detail = new CourseDetailResponse(
                course.getId(),
                course.getTitle(),
                course.getDescription(),
                course.getStatus() != null ? course.getStatus().name() : null,
                course.getInstructor() != null ? course.getInstructor().getId() : null,
                course.getInstructor() != null ? course.getInstructor().getName() : "Instructor",
                course.getCreatedAt(),
                lectureResponses.size(),
                avgRating != null ? Math.round(avgRating * 10.0) / 10.0 : null,
                totalReviews,
                enrolled,
                bookmarked,
                lectureResponses
        );
        detail.setCategory(course.getCategory() != null && !course.getCategory().isBlank() ? course.getCategory() : "General");
        detail.setInstructors(CourseInstructorResponse.resolveInstructorsForCourse(
                course, courseInstructorRepository, instructorProfileRepository));
        detail.setPrice(course.getPrice() != null ? course.getPrice() : BigDecimal.ZERO);
        detail.setFree(course.isFree());
        detail.setDiscountType(course.getDiscountType());
        detail.setDiscountValue(course.getDiscountValue());
        detail.setDiscountStartDate(course.getDiscountStartDate());
        detail.setDiscountEndDate(course.getDiscountEndDate());
        detail.setEnrollmentLimit(course.getEnrollmentLimit());
        if (coursePricingService != null) {
            CoursePricingResponse pr = coursePricingService.calculatePricing(course);
            if (pr != null) {
                detail.setDiscountAmount(pr.getDiscountAmount());
                detail.setDiscountedPrice(pr.getDiscountedPrice());
                detail.setTaxRate(pr.getTaxRate());
                detail.setTaxAmount(pr.getTaxAmount());
                detail.setFinalPayableAmount(pr.getFinalPayableAmount());
                detail.setEnrollmentLimitReached(pr.isEnrollmentLimitReached());
            }
        }
        return detail;
    }

    /**
     * FR-I59 - Retrieve all instructors associated with a course, including roles and basic profile info.
     * Respects draft privacy: non-published courses require associated instructor or admin access.
     */
    @Transactional(readOnly = true)
    public List<CourseInstructorResponse> getCourseInstructors(Integer courseId, User currentUser) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        verifyCourseVisibleToUser(course, currentUser);

        return CourseInstructorResponse.resolveInstructorsForCourse(
                course, courseInstructorRepository, instructorProfileRepository);
    }

    /**
     * Enrolls an authenticated student in the specified course.
     */
    @Transactional
    public EnrollmentResponse enrollCourse(User currentUser, Integer courseId) {
        if (!"student".equalsIgnoreCase(currentUser.getRole())) {
            throw new AccessDeniedException("Only students can enroll in courses");
        }

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        if (course.isDeleted() || course.getStatus() != CourseStatus.PUBLISHED) {
            throw new AccessDeniedException("Cannot enroll in a course that is not published");
        }

        // FR-I10: Prevent enrollment when course enrollment limit is reached
        if (coursePricingService != null && coursePricingService.isEnrollmentLimitReached(course)) {
            throw new IllegalStateException("Course enrollment limit has been reached");
        } else if (course.getEnrollmentLimit() != null && course.getEnrollmentLimit() > 0) {
            long currentCount = enrollmentRepository.countByCourseId(course.getId());
            if (currentCount >= course.getEnrollmentLimit()) {
                throw new IllegalStateException("Course enrollment limit has been reached");
            }
        }

        if (enrollmentRepository.existsByStudentIdAndCourseId(currentUser.getId(), courseId)) {
            return new EnrollmentResponse(true, "Already enrolled in this course", courseId, true);
        }

        if (isPaidCourse(course)) {
            boolean paid = paymentRepository != null
                    && paymentRepository.existsByStudentIdAndCourseIdAndStatus(currentUser.getId(), courseId, "success");
            if (!paid) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.PAYMENT_REQUIRED,
                        "Payment is required before enrolling in this paid course");
            }
        }

        Enrollment enrollment = new Enrollment(currentUser, course);
        enrollmentRepository.save(enrollment);

        return new EnrollmentResponse(true, "Successfully enrolled in " + course.getTitle(), courseId, true);
    }

    private boolean isPaidCourse(Course course) {
        if (course == null) {
            return false;
        }
        if (coursePricingService != null) {
            try {
                CoursePricingResponse pricing = coursePricingService.calculatePricing(course.getId());
                if (pricing != null) {
                    return !pricing.isFree()
                            && pricing.getFinalPayableAmount() != null
                            && pricing.getFinalPayableAmount().compareTo(BigDecimal.ZERO) > 0;
                }
            } catch (Exception ignored) {
                // Fall back to entity price if pricing lookup is not stubbed in unit tests
            }
        }
        return course.getPrice() != null && course.getPrice().compareTo(BigDecimal.ZERO) > 0;
    }

    /**
     * Returns lectures for a course. Video fields are only populated for the course's
     * instructor or an enrolled student; everyone else receives the syllabus outline only.
     */
    @Transactional(readOnly = true)
    public List<LectureResponse> getCourseLectures(Integer courseId, User currentUser) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        verifyCourseVisibleToUser(course, currentUser);

        boolean canViewContent = canViewContent(course, currentUser);
        return lectureRepository.findByCourseIdOrderByOrderIndexAsc(course.getId()).stream()
                .map(l -> canViewContent ? LectureResponse.fromEntity(l) : LectureResponse.previewOf(l))
                .toList();
    }

    /**
     * FR-I07, FR-I09 & FR-I12: Non-published courses are visible only to associated instructors
     * and authorized admins. However, for UNPUBLISHED and ARCHIVED courses, already-enrolled students
     * retain access to course details and learning materials. Deleted courses are inaccessible to all.
     */
    private void verifyCourseVisibleToUser(Course course, User currentUser) {
        if (course.isDeleted()) {
            throw new AccessDeniedException("Access denied: this course has been deleted");
        }
        if (course.getStatus() == CourseStatus.PUBLISHED) {
            return;
        }
        if (isAssociatedInstructorOrAdmin(course, currentUser)) {
            return;
        }
        if (currentUser != null && (course.getStatus() == CourseStatus.UNPUBLISHED || course.getStatus() == CourseStatus.ARCHIVED)
                && enrollmentRepository != null
                && enrollmentRepository.existsByStudentIdAndCourseId(currentUser.getId(), course.getId())) {
            return;
        }
        throw new AccessDeniedException("Access denied: this course is not publicly available");
    }

    private boolean isAssociatedInstructorOrAdmin(Course course, User currentUser) {
        if (currentUser == null) {
            return false;
        }
        if ("admin".equalsIgnoreCase(currentUser.getRole())) {
            return true;
        }
        if (course.getInstructor() != null
                && course.getInstructor().getId().equals(currentUser.getId())) {
            return true;
        }
        return courseInstructorRepository != null
                && courseInstructorRepository.existsByCourseIdAndInstructorId(course.getId(), currentUser.getId());
    }

    /**
     * True when the user may see lecture video data: an admin, an associated instructor,
     * or a student enrolled in a published/non-draft course. Anonymous users never can.
     */
    private boolean canViewContent(Course course, User currentUser) {
        if (currentUser == null) {
            return false;
        }
        if (course.isDeleted()) {
            return false;
        }
        if (isAssociatedInstructorOrAdmin(course, currentUser)) {
            return true;
        }
        if (course.getStatus() == CourseStatus.DRAFT) {
            return false;
        }
        return enrollmentRepository.existsByStudentIdAndCourseId(currentUser.getId(), course.getId());
    }

    /**
     * FR-I12: Retrieve issued certificates for the authenticated student.
     */
    @Transactional(readOnly = true)
    public List<CertificateResponse> getStudentCertificates(User currentUser) {
        if (currentUser == null || certificateRepository == null) {
            return List.of();
        }
        return certificateRepository.findByStudentId(currentUser.getId()).stream()
                .map(CertificateResponse::fromEntity)
                .toList();
    }

    /**
     * FR-I12: Retrieve certificates issued for a course (subject to course visibility checks).
     */
    @Transactional(readOnly = true)
    public List<CertificateResponse> getCourseCertificates(Integer courseId, User currentUser) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));
        verifyCourseVisibleToUser(course, currentUser);
        if (certificateRepository == null) {
            return List.of();
        }
        return certificateRepository.findByCourseId(courseId).stream()
                .map(CertificateResponse::fromEntity)
                .toList();
    }

    /**
     * FR-I10 - Retrieve pricing breakdown, active discounts, taxes, and final payable amount (DR-PY03).
     */
    @Transactional(readOnly = true)
    public CoursePricingResponse getCoursePricing(Integer courseId) {
        if (coursePricingService != null) {
            return coursePricingService.calculatePricing(courseId);
        }
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));
        CoursePricingResponse resp = new CoursePricingResponse();
        resp.setCourseId(course.getId());
        resp.setCourseTitle(course.getTitle());
        resp.setBasePrice(course.getPrice() != null ? course.getPrice() : BigDecimal.ZERO);
        resp.setInstructorPrice(course.getPrice() != null ? course.getPrice() : BigDecimal.ZERO);
        resp.setFree(course.isFree());
        resp.setEnrollmentLimit(course.getEnrollmentLimit());
        return resp;
    }
}
