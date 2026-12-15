package com.olp.security;

import com.olp.controller.AuthController;
import com.olp.controller.MediaStreamController;
import com.olp.controller.StorageController;
import com.olp.dto.ApiResponse;
import com.olp.dto.CoursePricingResponse;
import com.olp.dto.TranscoderWebhookRequest;
import com.olp.entity.Course;
import com.olp.entity.CourseStatus;
import com.olp.entity.Lesson;
import com.olp.entity.User;
import com.olp.entity.VideoUpload;
import com.olp.entity.VideoUploadStatus;
import com.olp.exception.GlobalExceptionHandler;
import com.olp.exception.OtpExpiredException;
import com.olp.exception.OtpInvalidException;
import com.olp.exception.TooManyOtpAttemptsException;
import com.olp.repository.*;
import com.olp.service.*;
import com.olp.service.storage.LocalStorageService;
import com.olp.service.storage.ObjectStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Phase1SecurityRegressionTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void globalExceptionHandler_mapsOtpAndConflictExceptionsWithout500() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        assertEquals(400, handler.handleOtpBadRequest(new OtpInvalidException("bad otp")).getStatusCode().value());
        assertEquals(400, handler.handleOtpBadRequest(new OtpExpiredException("expired otp")).getStatusCode().value());
        assertEquals(429, handler.handleTooManyOtpAttempts(new TooManyOtpAttemptsException("too many")).getStatusCode().value());
        assertEquals(409, handler.handleDataIntegrity(new DataIntegrityViolationException("dup")).getStatusCode().value());
        assertEquals(405, handler.handleMethodNotSupported(new HttpRequestMethodNotSupportedException("GET")).getStatusCode().value());
    }

    @Test
    void enrollCourse_blocksUnpaidCourseWith402AndAllowsSettledPayment() {
        CourseRepository courseRepo = mock(CourseRepository.class);
        LectureRepository lectureRepo = mock(LectureRepository.class);
        ReviewRepository reviewRepo = mock(ReviewRepository.class);
        BookmarkRepository bookmarkRepo = mock(BookmarkRepository.class);
        EnrollmentRepository enrollmentRepo = mock(EnrollmentRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        CoursePricingService pricingService = mock(CoursePricingService.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);

        CourseCatalogService service = new CourseCatalogService(
                courseRepo, lectureRepo, reviewRepo, bookmarkRepo, enrollmentRepo, userRepo,
                null, null, pricingService, null);
        ReflectionTestUtils.setField(service, "paymentRepository", paymentRepo);

        User student = new User("Alice", "alice@student.com", "pw", "student", "active");
        student.setId(4);
        Course paidCourse = new Course(new User("Sarah", "sarah@instructor.com", "pw", "instructor"), "Paid Course", "Desc", CourseStatus.PUBLISHED);
        paidCourse.setId(10);
        paidCourse.setPrice(new BigDecimal("999.00"));

        CoursePricingResponse pricing = new CoursePricingResponse();
        pricing.setFree(false);
        pricing.setFinalPayableAmount(new BigDecimal("999.00"));

        when(courseRepo.findById(10)).thenReturn(Optional.of(paidCourse));
        when(pricingService.calculatePricing(10)).thenReturn(pricing);
        when(enrollmentRepo.existsByStudentIdAndCourseId(4, 10)).thenReturn(false);
        when(paymentRepo.existsByStudentIdAndCourseIdAndStatus(4, 10, "success")).thenReturn(false);

        ResponseStatusException unpaidEx = assertThrows(ResponseStatusException.class,
                () -> service.enrollCourse(student, 10));
        assertEquals(HttpStatus.PAYMENT_REQUIRED, unpaidEx.getStatusCode());

        when(paymentRepo.existsByStudentIdAndCourseIdAndStatus(4, 10, "success")).thenReturn(true);
        assertTrue(service.enrollCourse(student, 10).enrolled());
    }

    @Test
    void storageAndMediaControllers_enforceAuthzAndServeSynthesizedSegment() {
        ObjectStorageService storage = mock(ObjectStorageService.class);
        LocalStorageService local = mock(LocalStorageService.class);
        EnrollmentRepository enrollRepo = mock(EnrollmentRepository.class);
        CourseInstructorRepository ciRepo = mock(CourseInstructorRepository.class);

        StorageController storageController = new StorageController(storage, local);
        ReflectionTestUtils.setField(storageController, "enrollmentRepository", enrollRepo);
        ReflectionTestUtils.setField(storageController, "courseInstructorRepository", ciRepo);

        User student = new User("Alice", "alice@student.com", "pw", "student", "active");
        student.setId(4);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(student, null, List.of()));

        assertThrows(ResponseStatusException.class, () -> storageController.getPublicFile("../secret.txt"));
        assertThrows(ResponseStatusException.class, () -> storageController.generatePresignedDownloadUrl("credentials/2/id.pdf", 60L));

        when(enrollRepo.existsByStudentIdAndCourseId(4, 99)).thenReturn(false);
        assertThrows(ResponseStatusException.class, () -> storageController.getPublicFile("courses/99/notes.pdf"));

        VideoUploadRepository uploadRepo = mock(VideoUploadRepository.class);
        MediaStreamController mediaController = new MediaStreamController(storage, uploadRepo);
        ReflectionTestUtils.setField(mediaController, "enrollmentRepository", enrollRepo);
        ReflectionTestUtils.setField(mediaController, "courseInstructorRepository", ciRepo);

        User uploader = new User("Sarah", "sarah@instructor.com", "pw", "instructor", "active");
        uploader.setId(2);
        Lesson lesson = new Lesson();
        lesson.setId(1);
        VideoUpload upload = new VideoUpload("vid-1", lesson, uploader, "intro.mp4", "video/mp4", 1024L, 512L, 2);

        when(uploadRepo.findById("vid-1")).thenReturn(Optional.of(upload));
        assertThrows(ResponseStatusException.class, () -> mediaController.streamHls("vid-1", "segment_000.ts"));

        // Clear auth (non-filter direct call / admin) verifies synthesized segment_000.ts returns 200 Video/MP2T instead of 404
        SecurityContextHolder.clearContext();
        when(storage.exists("media/hls/vid-1/segment_000.ts")).thenReturn(false);
        ResponseEntity<Resource> segResp = mediaController.streamHls("vid-1", "segment_000.ts");
        assertEquals(HttpStatus.OK, segResp.getStatusCode());
        assertEquals("video/mp2t", Objects.requireNonNull(segResp.getHeaders().getContentType()).toString());
    }

    @Test
    void videoWebhook_rejectsBlankSecret_andSubscriptionIgnoresClientTotalAndApprovesIn24hWindow() {
        VideoUploadService uploadService = new VideoUploadService(
                mock(VideoUploadRepository.class), mock(LessonRepository.class), mock(CourseRepository.class),
                mock(CourseInstructorRepository.class), mock(UserRepository.class), mock(VideoStorageService.class),
                mock(VideoTranscodeService.class), mock(ContentDeclarationService.class),
                mock(EmailService.class), mock(ApplicationEventPublisher.class));
        uploadService.setWebhookSecret("");

        assertThrows(AccessDeniedException.class, () -> uploadService.processTranscoderWebhook(
                "olp-transcoder-secret-2026", new TranscoderWebhookRequest("v1", VideoUploadStatus.READY, null, null, null)));

        PaymentAuditService audit = mock(PaymentAuditService.class);
        WalletRepository locks = mock(WalletRepository.class);
        SimulatedPaymentMethods methods = mock(SimulatedPaymentMethods.class);
        PaymentService payments = mock(PaymentService.class);
        CourseRepository courses = mock(CourseRepository.class);
        PaymentPolicyService policies = mock(PaymentPolicyService.class);
        PaymentSubscriptionService subs = new PaymentSubscriptionService(audit, locks, methods, payments, courses, policies, null);

        User student = new User("Alice", "alice@student.com", "pw", "student", "active");
        student.setId(4);
        Course c = new Course();
        c.setId(10);
        c.setTitle("Sub Course");
        c.setStatus(CourseStatus.PUBLISHED);
        when(courses.findById(10)).thenReturn(Optional.of(c));
        when(policies.price(c)).thenReturn(new BigDecimal("499.00"));
        when(methods.list(student)).thenReturn(List.of(Map.of("token", "tok1", "method", "upi")));
        when(audit.list("subscription.created")).thenReturn(List.of());

        Map<String, Object> created = subs.create(student, 10, "tok1", true, 3, "Quarterly", new BigDecimal("1.00"), new BigDecimal("1.00"));
        assertEquals(new BigDecimal("1497.00"), created.get("totalPlanCost"));

        // Soft-deleted course rejected
        c.setDeleted(true);
        assertThrows(IllegalArgumentException.class, () -> subs.create(student, 10, "tok1", true));
        c.setDeleted(false);

        // Approve inside 24h pre-due notice window (due in 10 hours, notice already sent) succeeds
        String dueSoon = Instant.now().plus(10, ChronoUnit.HOURS).toString();
        String cycle = "sub_win-" + dueSoon;
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", "sub_win");
        state.put("owner", 4);
        state.put("courseId", 10);
        state.put("status", "active");
        state.put("token", "tok1");
        state.put("nextRenewalAt", dueSoon);
        when(audit.get("sub_win")).thenReturn(state);
        when(audit.list("subscription.renewed")).thenReturn(List.of());
        when(audit.exists("notice-" + cycle)).thenReturn(true);
        com.olp.dto.PaymentOrderResponse orderResp = new com.olp.dto.PaymentOrderResponse();
        orderResp.setOrderId("ORD-WIN");
        orderResp.setAmount(new BigDecimal("499.00"));
        when(payments.createPaymentOrder(eq(student), any())).thenReturn(orderResp);

        Map<String, Object> approved = subs.approve(student, "sub_win", true, new BigDecimal("499.00"), "req-win-1");
        assertEquals("ORD-WIN", approved.get("orderId"));
    }

    @Test
    void authController_redirectsPasswordResetGetToFrontend() {
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService);
        ReflectionTestUtils.setField(controller, "frontendUrl", "http://localhost:3000/");

        ResponseEntity<Void> redirect = controller.openPasswordResetForm("tok+1");
        assertEquals(HttpStatus.FOUND, redirect.getStatusCode());
        assertEquals("http://localhost:3000/#reset-password?token=tok%2B1",
                Objects.requireNonNull(redirect.getHeaders().getLocation()).toString());

        when(authService.verifyEmail("vtok")).thenReturn(new ApiResponse(true, "Verified"));
        ResponseEntity<Void> verifyRedirect = controller.verifyEmailFromBrowser("vtok");
        assertEquals(HttpStatus.FOUND, verifyRedirect.getStatusCode());
        assertTrue(Objects.requireNonNull(verifyRedirect.getHeaders().getLocation()).toString().contains("#verify-email?verified=1"));
    }
}
