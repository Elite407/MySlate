package com.olp.controller;

import com.olp.dto.CourseDetailResponse;
import com.olp.dto.EnrollmentResponse;
import com.olp.dto.LectureResponse;
import com.olp.dto.PublicCourseResponse;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.service.CourseCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourseControllerTest {

    @Mock
    private CourseCatalogService courseCatalogService;

    @InjectMocks
    private CourseController courseController;

    private User student;
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        student = new User("Sam Student", "sam@example.com", "hash", "student");
        student.setId(7);
        authentication = new UsernamePasswordAuthenticationToken(student, null);
    }

    private PublicCourseResponse publicCourse(Integer id, String title) {
        PublicCourseResponse course = new PublicCourseResponse();
        course.setId(id);
        course.setTitle(title);
        return course;
    }

    @Test
    void testGetCourses_AnonymousVisitorWithNullAuthentication() {
        List<PublicCourseResponse> courses = List.of(publicCourse(1, "Spring Boot"));
        when(courseCatalogService.getPublishedCourses(null, null)).thenReturn(courses);

        ResponseEntity<List<PublicCourseResponse>> response = courseController.getCourses(null, null);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(1, response.getBody().size());
        verify(courseCatalogService, times(1)).resolveUserOptional(null);
    }

    @Test
    void testGetCourses_AuthenticatedUserWithSearchTerm() {
        List<PublicCourseResponse> courses = List.of(publicCourse(2, "Java Basics"), publicCourse(3, "Advanced Java"));
        when(courseCatalogService.resolveUserOptional(authentication)).thenReturn(student);
        when(courseCatalogService.getPublishedCourses("java", student)).thenReturn(courses);

        ResponseEntity<List<PublicCourseResponse>> response = courseController.getCourses("java", authentication);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(2, response.getBody().size());
        verify(courseCatalogService, times(1)).getPublishedCourses("java", student);
    }

    @Test
    void testGetCourses_EmptyCatalogReturnsEmptyList() {
        when(courseCatalogService.getPublishedCourses("nothing", null)).thenReturn(List.of());

        ResponseEntity<List<PublicCourseResponse>> response = courseController.getCourses("nothing", null);

        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().isEmpty());
    }

    @Test
    void testGetCourseDetail_ReturnsDetailForResolvedUser() {
        CourseDetailResponse detail = new CourseDetailResponse();
        detail.setId(10);
        detail.setTitle("Spring Boot");
        when(courseCatalogService.resolveUserOptional(authentication)).thenReturn(student);
        when(courseCatalogService.getCourseDetail(10, student)).thenReturn(detail);

        ResponseEntity<CourseDetailResponse> response = courseController.getCourseDetail(10, authentication);

        assertEquals(200, response.getStatusCode().value());
        assertSame(detail, response.getBody());
    }

    @Test
    void testGetCourseDetail_NotFoundPropagates() {
        when(courseCatalogService.getCourseDetail(99, null))
                .thenThrow(new ResourceNotFoundException("Course not found"));

        assertThrows(ResourceNotFoundException.class, () -> courseController.getCourseDetail(99, null));
    }

    @Test
    void testGetCourseLectures_ReturnsLecturesForAnonymousVisitor() {
        LectureResponse lecture = new LectureResponse();
        lecture.setId(1);
        lecture.setTitle("Intro");
        when(courseCatalogService.getCourseLectures(10, null)).thenReturn(List.of(lecture));

        ResponseEntity<List<LectureResponse>> response = courseController.getCourseLectures(10, null);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(1, response.getBody().size());
        assertEquals("Intro", response.getBody().get(0).getTitle());
    }

    @Test
    void testEnrollCourse_ResolvesUserThenEnrolls() {
        EnrollmentResponse enrollment = new EnrollmentResponse(true, "Enrolled successfully", 10, true);
        when(courseCatalogService.resolveUser(authentication)).thenReturn(student);
        when(courseCatalogService.enrollCourse(student, 10)).thenReturn(enrollment);

        ResponseEntity<EnrollmentResponse> response = courseController.enrollCourse(10, authentication);

        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getBody().success());
        assertTrue(response.getBody().enrolled());
        assertEquals(10, response.getBody().courseId());
    }

    @Test
    void testEnrollCourse_ServiceFailurePropagates() {
        when(courseCatalogService.resolveUser(authentication)).thenReturn(student);
        when(courseCatalogService.enrollCourse(student, 5))
                .thenThrow(new IllegalArgumentException("Course is not available for enrollment"));

        assertThrows(IllegalArgumentException.class, () -> courseController.enrollCourse(5, authentication));
    }
}
