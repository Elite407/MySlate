package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.*;
import com.olp.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Phase2RegressionTest {

    @Test
    void catalogService_usesCachedSnapshotProvider_andSupportsFiltersAndSorting() {
        CourseRepository courseRepo = mock(CourseRepository.class);
        LectureRepository lectureRepo = mock(LectureRepository.class);
        ReviewRepository reviewRepo = mock(ReviewRepository.class);
        BookmarkRepository bookmarkRepo = mock(BookmarkRepository.class);
        EnrollmentRepository enrollmentRepo = mock(EnrollmentRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CatalogSnapshotProvider provider = mock(CatalogSnapshotProvider.class);

        CourseCatalogService catalogService = new CourseCatalogService(
                courseRepo, lectureRepo, reviewRepo, bookmarkRepo, enrollmentRepo, userRepo);
        ReflectionTestUtils.setField(catalogService, "catalogSnapshotProvider", provider);

        CatalogSnapshotProvider.CatalogCourse c1 = new CatalogSnapshotProvider.CatalogCourse(
                1, "Java Systems", "Core backend", "Backend", "PUBLISHED",
                10, "Prof. James", LocalDateTime.now().minusDays(2), 18, 4.9, 12,
                new BigDecimal("999.00"), new BigDecimal("999.00"), false, 100, List.of());
        CatalogSnapshotProvider.CatalogCourse c2 = new CatalogSnapshotProvider.CatalogCourse(
                2, "SQL Basics", "Free SQL course", "Databases", "PUBLISHED",
                11, "Dr. Sarah", LocalDateTime.now().minusDays(1), 10, null, 0,
                BigDecimal.ZERO, BigDecimal.ZERO, true, null, List.of());

        when(provider.publishedCatalog()).thenReturn(List.of(c1, c2));

        List<PublicCourseResponse> freeOnly = catalogService.getPublishedCourses(
                null, "Databases", true, null, null, null);
        assertEquals(1, freeOnly.size());
        assertEquals(2, freeOnly.get(0).getId());
        assertNull(freeOnly.get(0).getAverageRating());
        assertTrue(freeOnly.get(0).isFree());

        List<PublicCourseResponse> sortedByPriceDesc = catalogService.getPublishedCourses(
                null, null, null, null, "price_desc", null);
        assertEquals(List.of(1, 2), sortedByPriceDesc.stream().map(PublicCourseResponse::getId).toList());

        verify(courseRepo, never()).findAll();
        verify(courseRepo, never()).findPublishedCourses(any());
    }

    @Test
    void aiAssistantAndGamificationAndCertificate_respectAdminPlatformSettings() {
        AdminPlatformConfigService platformConfig = mock(AdminPlatformConfigService.class);
        when(platformConfig.isAiAssistantEnabled()).thenReturn(false);
        when(platformConfig.isIntegrationEnabled("AI_SERVICE")).thenReturn(true);
        when(platformConfig.isGamificationEnabled()).thenReturn(false);
        when(platformConfig.getCertificateIssuerName()).thenReturn("Slate Academy Official");

        StudentAiLearningService aiService = new StudentAiLearningService(
                mock(CourseRepository.class), mock(EnrollmentRepository.class), mock(LectureRepository.class),
                mock(LectureMaterialRepository.class), mock(QuestionRepository.class),
                mock(QuizAttemptAnswerRepository.class), mock(ExamAttemptRepository.class),
                mock(AiLearningQueryRepository.class));
        ReflectionTestUtils.setField(aiService, "platformConfigService", platformConfig);

        User student = new User("Alice", "alice@olp.com", "hash", "student", "active");
        student.setId(5);
        AiAskRequest req = new AiAskRequest();
        req.setCourseId(1);
        req.setPrompt("Explain loops");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> aiService.askAssistant(student, req));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());

        StudentGamificationRepository gamRepo = mock(StudentGamificationRepository.class);
        StudentBadgeRepository badgeRepo = mock(StudentBadgeRepository.class);
        when(gamRepo.findByStudentId(5)).thenReturn(Optional.of(new StudentGamification(student)));
        when(badgeRepo.findByStudentId(5)).thenReturn(List.of());
        StudentGamificationService gamService = new StudentGamificationService(
                gamRepo, mock(GamificationPointLogRepository.class), mock(BadgeRepository.class), badgeRepo,
                mock(LearningChallengeRepository.class), mock(StudentChallengeProgressRepository.class),
                mock(CourseGamificationRuleRepository.class), mock(StudentLeaderboardPreferenceRepository.class),
                mock(EnrollmentRepository.class), mock(CourseRepository.class));
        ReflectionTestUtils.setField(gamService, "platformConfigService", platformConfig);

        gamService.recordActivity(student, "LECTURE_COMPLETED", 1, "Done", 10);
        verify(gamRepo, never()).save(any());

        CertificatePdfService pdfService = new CertificatePdfService("test-secret");
        ReflectionTestUtils.setField(pdfService, "platformConfigService", platformConfig);
        CertificateResponse cert = new CertificateResponse();
        cert.setCertificateCode("OLP-1-5-XYZ");
        cert.setStudentName("Alice");
        cert.setCourseTitle("Algorithms");
        byte[] pdf = pdfService.renderCertificatePdf(cert);
        assertTrue(new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"));
    }

    @Test
    void retentionScheduler_enforcesMonitoringAndAuditAndAnonymizationPolicies() {
        PlatformSettingRepository settingRepo = mock(PlatformSettingRepository.class);
        IntegrationConfigRepository integrationRepo = mock(IntegrationConfigRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        ExamMonitoringLogRepository examLogRepo = mock(ExamMonitoringLogRepository.class);
        AdminAuditLogRepository auditLogRepo = mock(AdminAuditLogRepository.class);
        AdminAuditService auditService = mock(AdminAuditService.class);

        when(settingRepo.findByCategoryOrderBySettingKeyAsc("COMPLIANCE")).thenReturn(List.of());
        when(examLogRepo.deleteByEventTimestampBefore(any())).thenReturn(3);
        when(auditLogRepo.deleteByCreatedAtBefore(any())).thenReturn(2);
        User stale = new User("Temp User", "temp@olp.com", "hash", "student", "inactive");
        stale.setId(99);
        stale.setDeleted(true);
        stale.setDeletedAt(LocalDateTime.now().minusDays(120));
        when(userRepo.findSoftDeletedBefore(any())).thenReturn(List.of(stale));

        AdminPlatformConfigService configService = new AdminPlatformConfigService(
                settingRepo, integrationRepo, userRepo, null, null, null, auditService);
        ReflectionTestUtils.setField(configService, "examMonitoringLogRepository", examLogRepo);
        ReflectionTestUtils.setField(configService, "adminAuditLogRepository", auditLogRepo);

        int purged = configService.enforceRetentionPolicies();
        assertEquals(6, purged);
        assertEquals("Deleted User", stale.getName());
        assertEquals("deleted_99@anonymized.invalid", stale.getEmail());
        verify(userRepo).save(stale);
    }

    @Test
    void adminService_rejectsInvalidSortField_andCouponHandlesFixedDiscountWithoutPercentage() {
        AdminService adminService = new AdminService(mock(UserRepository.class), mock(CourseRepository.class));
        assertThrows(IllegalArgumentException.class,
                () -> adminService.getUsers(null, null, null, 0, 10, "passwordHash", "asc"));
        assertThrows(IllegalArgumentException.class,
                () -> adminService.getCourses(null, null, 0, 10, "invalidField", "desc"));

        CouponRepository couponRepo = mock(CouponRepository.class);
        CouponService couponService = new CouponService(couponRepo, mock(CouponUsageRepository.class));
        Coupon fixedCoupon = new Coupon();
        fixedCoupon.setCode("FLAT150");
        fixedCoupon.setFixedDiscountAmount(new BigDecimal("150.00"));
        fixedCoupon.setDiscountPercentage(null);
        fixedCoupon.setValidUntil(LocalDateTime.now().plusDays(5));
        fixedCoupon.setIsActive(true);
        when(couponRepo.findByCodeIgnoreCase("FLAT150")).thenReturn(Optional.of(fixedCoupon));

        User student = new User("Bob", "bob@olp.com", "hash", "student", "active");
        student.setId(6);
        Map<String, Object> applied = couponService.validateAndApply("FLAT150", new BigDecimal("500.00"), student);
        assertEquals(new BigDecimal("150.00"), applied.get("discountAmount"));
        assertEquals(new BigDecimal("350.00"), applied.get("finalPayableAmount"));
    }

    @Test
    void adminCanReviewCredentialDocument_andCompletionCombinesLecturesAndLessons() {
        InstructorCredentialRepository credRepo = mock(InstructorCredentialRepository.class);
        InstructorMediaService mediaService = new InstructorMediaService(
                mock(UserRepository.class), mock(InstructorProfileRepository.class),
                credRepo, mock(InstructorUploadHistoryRepository.class), mock(FileStorageService.class));

        User inst = new User("Sarah", "sarah@olp.com", "hash", "instructor", "pending");
        inst.setId(2);
        InstructorCredential cred = new InstructorCredential(
                inst, "degree.pdf", "stored-degree.pdf", "application/pdf", 1024L, "DEGREE", "ACTIVE");
        cred.setId(55);
        when(credRepo.findById(55)).thenReturn(Optional.of(cred));
        when(credRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        InstructorCredentialResponse reviewed = mediaService.reviewCredentialForAdmin(2, 55, "VERIFIED");
        assertEquals("VERIFIED", reviewed.getStatus());

        CourseRepository courseRepo = mock(CourseRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        EnrollmentRepository enrollmentRepo = mock(EnrollmentRepository.class);
        CourseCompletionCriteriaRepository criteriaRepo = mock(CourseCompletionCriteriaRepository.class);
        CertificateRepository certRepo = mock(CertificateRepository.class);
        LessonRepository lessonRepo = mock(LessonRepository.class);
        LessonProgressRepository lessonProgRepo = mock(LessonProgressRepository.class);
        LectureRepository lectureRepo = mock(LectureRepository.class);
        LectureProgressRepository lectureProgRepo = mock(LectureProgressRepository.class);
        QuizRepository quizRepo = mock(QuizRepository.class);

        Course course = new Course(inst, "Mixed Course", "Desc", CourseStatus.PUBLISHED);
        course.setId(10);
        User student = new User("Alice", "alice@olp.com", "hash", "student", "active");
        student.setId(5);

        Lecture lec = new Lecture(course, "Intro Lecture", "https://youtu.be/dQw4w9WgXcQ", "dQw4w9WgXcQ", 1);
        lec.setId(100);
        Lesson les = new Lesson();
        les.setId(200);
        les.setTitle("Module 1 Lesson");
        les.setIsReleased(true);

        when(enrollmentRepo.existsByStudentIdAndCourseId(5, 10)).thenReturn(true);
        when(criteriaRepo.findByCourseId(10)).thenReturn(Optional.empty());
        when(lectureRepo.findByCourseIdOrderByOrderIndexAsc(10)).thenReturn(List.of(lec));
        when(lessonRepo.findByCourseId(10)).thenReturn(List.of(les));
        when(lectureProgRepo.countCompletedByStudentIdAndLectureIds(eq(5), eq(Set.of(100)))).thenReturn(1L);
        when(lessonProgRepo.countCompletedByStudentIdAndLessonIds(eq(5), eq(Set.of(200)))).thenReturn(0L);
        when(quizRepo.findByCourseIdAndStatusOrderByCreatedAtDesc(10, QuizStatus.PUBLISHED)).thenReturn(List.of());
        when(certRepo.findByCourseId(10)).thenReturn(List.of());

        CourseCompletionService completionService = new CourseCompletionService(
                courseRepo, userRepo, criteriaRepo, certRepo, enrollmentRepo,
                lessonRepo, lessonProgRepo, lectureRepo, lectureProgRepo,
                quizRepo, mock(QuizAttemptRepository.class),
                mock(CourseInstructorRepository.class), mock(CourseAuditService.class));

        CompletionEvaluationResult result = completionService.evaluate(student, course);
        assertEquals(2, result.getTotalLessons());
        assertEquals(1, result.getCompletedLessons());
        assertEquals(50.0, result.getLessonCompletionPercentage());
        assertFalse(result.isLessonCriteriaSatisfied());
    }
}
