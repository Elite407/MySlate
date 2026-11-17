package com.olp.service;

import com.olp.dto.CourseDetailResponse;
import com.olp.dto.EnrollmentResponse;
import com.olp.dto.LectureResponse;
import com.olp.dto.PublicCourseResponse;
import com.olp.entity.Course;
import com.olp.entity.Enrollment;
import com.olp.entity.User;
import com.olp.exception.InvalidCredentialsException;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class CourseCatalogService {

    private final CourseRepository courseRepository;
    private final LectureRepository lectureRepository;
    private final BookmarkRepository bookmarkRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final UserRepository userRepository;
    private final CatalogSnapshotProvider catalogSnapshots;

    public CourseCatalogService(CourseRepository courseRepository,
                                LectureRepository lectureRepository,
                                BookmarkRepository bookmarkRepository,
                                EnrollmentRepository enrollmentRepository,
                                UserRepository userRepository,
                                CatalogSnapshotProvider catalogSnapshots) {
        this.courseRepository = courseRepository;
        this.lectureRepository = lectureRepository;
        this.bookmarkRepository = bookmarkRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.userRepository = userRepository;
        this.catalogSnapshots = catalogSnapshots;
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

    /**
     * Public course catalog — returns all published courses.
     * The user-independent data comes from {@link CatalogSnapshotProvider} (cached); only the
     * per-user enrolled / bookmarked flags are queried here, in one batched query each.
     * Deliberately not @Transactional so a cache hit never takes a database connection.
     */
    public List<PublicCourseResponse> getPublishedCourses(String search, User currentUser) {
        List<CatalogSnapshotProvider.CatalogCourse> courses = catalogSnapshots.publishedCatalog();

        if (search != null && !search.trim().isEmpty()) {
            String term = search.trim().toLowerCase();
            courses = courses.stream()
                    .filter(c -> c.title().toLowerCase().contains(term) ||
                            (c.description() != null && c.description().toLowerCase().contains(term)))
                    .toList();
        }

        if (courses.isEmpty()) {
            return List.of();
        }

        Set<Integer> enrolledIds = Set.of();
        Set<Integer> bookmarkedIds = Set.of();
        if (currentUser != null) {
            List<Integer> courseIds = courses.stream().map(CatalogSnapshotProvider.CatalogCourse::id).toList();
            enrolledIds = new HashSet<>(enrollmentRepository.findEnrolledCourseIds(currentUser.getId(), courseIds));
            bookmarkedIds = new HashSet<>(bookmarkRepository.findBookmarkedCourseIds(currentUser.getId(), courseIds));
        }

        final Set<Integer> enrolledSet = enrolledIds;
        final Set<Integer> bookmarkedSet = bookmarkedIds;

        return courses.stream().map(c -> new PublicCourseResponse(
                c.id(),
                c.title(),
                c.description(),
                c.status(),
                c.instructorId(),
                c.instructorName(),
                c.createdAt(),
                c.totalLectures(),
                c.averageRating() != null ? Math.round(c.averageRating() * 10.0) / 10.0 : 4.8,
                c.totalReviews(),
                enrolledSet.contains(c.id()),
                bookmarkedSet.contains(c.id())
        )).toList();
    }

    /**
     * Course details with lecture curriculum and review info.
     * Course data is cached; access to unmasked lecture content and the enrolled / bookmarked
     * flags are decided per user. Not @Transactional so a cache hit never takes a connection.
     */
    public CourseDetailResponse getCourseDetail(Integer courseId, User currentUser) {
        CatalogSnapshotProvider.CourseSnapshot course = catalogSnapshots.courseSnapshot(courseId);

        Integer currentUserId = currentUser != null ? currentUser.getId() : null;
        boolean enrolled = currentUserId != null &&
                enrollmentRepository.existsByStudentIdAndCourseId(currentUserId, courseId);
        boolean bookmarked = currentUserId != null &&
                bookmarkRepository.existsByStudentIdAndCourseId(currentUserId, courseId);

        boolean canViewContent = currentUser != null && (
                "admin".equalsIgnoreCase(currentUser.getRole())
                        || (course.instructorId() != null && course.instructorId().equals(currentUser.getId()))
                        || enrolled);
        List<LectureResponse> lectureResponses = canViewContent ? course.fullLectures() : course.previewLectures();

        return new CourseDetailResponse(
                course.id(),
                course.title(),
                course.description(),
                course.status(),
                course.instructorId(),
                course.instructorName(),
                course.createdAt(),
                lectureResponses.size(),
                course.averageRating() != null ? Math.round(course.averageRating() * 10.0) / 10.0 : 4.8,
                course.totalReviews(),
                enrolled,
                bookmarked,
                lectureResponses
        );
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

        if (enrollmentRepository.existsByStudentIdAndCourseId(currentUser.getId(), courseId)) {
            return new EnrollmentResponse(true, "Already enrolled in this course", courseId, true);
        }

        Enrollment enrollment = new Enrollment(currentUser, course);
        enrollmentRepository.save(enrollment);

        return new EnrollmentResponse(true, "Successfully enrolled in " + course.getTitle(), courseId, true);
    }

    /**
     * Returns lectures for a course. Video fields are only populated for the course's
     * instructor or an enrolled student; everyone else receives the syllabus outline only.
     */
    @Transactional(readOnly = true)
    public List<LectureResponse> getCourseLectures(Integer courseId, User currentUser) {
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new ResourceNotFoundException("Course not found with id: " + courseId));

        boolean canViewContent = canViewContent(course, currentUser);
        return lectureRepository.findByCourseIdOrderByOrderIndexAsc(course.getId()).stream()
                .map(l -> canViewContent ? LectureResponse.fromEntity(l) : LectureResponse.previewOf(l))
                .toList();
    }

    /**
     * True when the user may see lecture video data: the course's own instructor,
     * or a student enrolled in the course. Anonymous users never can.
     */
    private boolean canViewContent(Course course, User currentUser) {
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
        return enrollmentRepository.existsByStudentIdAndCourseId(currentUser.getId(), course.getId());
    }
}
