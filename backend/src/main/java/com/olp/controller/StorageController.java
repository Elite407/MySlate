package com.olp.controller;

import com.olp.dto.PresignedUrlRequest;
import com.olp.dto.PresignedUrlResponse;
import com.olp.entity.User;
import com.olp.repository.CourseInstructorRepository;
import com.olp.repository.EnrollmentRepository;
import com.olp.service.storage.LocalStorageService;
import com.olp.service.storage.ObjectStorageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Controller exposing Cloud Object Storage presigned URLs, local simulation endpoints,
 * and public file streaming (Issue #277, FR-I13, FR-I14).
 */
@RestController
@RequestMapping("/api/storage")
public class StorageController {

    private static final Pattern COURSE_KEY_PATTERN = Pattern.compile("^(?:courses|materials|videos|media/hls|media/dash)/([0-9]+)(?:/|$)");
    private static final Pattern CREDENTIAL_KEY_PATTERN = Pattern.compile("^(?:uploads/)?credentials/([0-9]+)(?:/|$)");

    private final ObjectStorageService objectStorageService;
    private final LocalStorageService localStorageService;

    @Autowired(required = false)
    private EnrollmentRepository enrollmentRepository;

    @Autowired(required = false)
    private CourseInstructorRepository courseInstructorRepository;

    @Autowired
    public StorageController(ObjectStorageService objectStorageService, LocalStorageService localStorageService) {
        this.objectStorageService = objectStorageService;
        this.localStorageService = localStorageService;
    }

    /**
     * Generate a pre-signed URL for client-side direct upload via HTTP PUT.
     */
    @PostMapping("/presigned-upload-url")
    @PreAuthorize("hasAnyRole('instructor', 'admin')")
    public ResponseEntity<PresignedUrlResponse> generatePresignedUploadUrl(@Valid @RequestBody PresignedUrlRequest request) {
        Duration duration = Duration.ofSeconds(request.getExpirationSeconds() != null ? request.getExpirationSeconds() : 3600L);
        String url = objectStorageService.generatePresignedUploadUrl(request.getKey(), request.getContentType(), duration);
        return ResponseEntity.ok(new PresignedUrlResponse(
                request.getKey(), url, "PUT", duration.getSeconds(), objectStorageService.getProviderName()
        ));
    }

    /**
     * Generate a pre-signed URL for client-side direct download/streaming via HTTP GET.
     */
    @GetMapping("/presigned-download-url")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PresignedUrlResponse> generatePresignedDownloadUrl(
            @RequestParam String key,
            @RequestParam(required = false, defaultValue = "3600") Long expirationSeconds) {
        String normalizedKey = validateSafeKey(key);
        authorizeKeyAccess(normalizedKey);
        Duration duration = Duration.ofSeconds(expirationSeconds != null ? expirationSeconds : 3600L);
        String url = objectStorageService.generatePresignedDownloadUrl(normalizedKey, duration);
        return ResponseEntity.ok(new PresignedUrlResponse(
                normalizedKey, url, "GET", duration.getSeconds(), objectStorageService.getProviderName()
        ));
    }

    /**
     * Local pre-signed upload simulation endpoint (handles PUT when running in LOCAL storage mode).
     */
    @PutMapping("/presigned/upload")
    public ResponseEntity<Void> handleLocalPresignedUpload(
            @RequestParam String key,
            @RequestParam long expires,
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String sig,
            HttpServletRequest request) {
        String effectiveToken = token != null && !token.isBlank() ? token : sig;
        if (!localStorageService.validateToken("UPLOAD", key, expires, effectiveToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid or expired pre-signed upload signature");
        }

        try (InputStream is = request.getInputStream()) {
            long contentLength = request.getContentLengthLong() > 0 ? request.getContentLengthLong() : 0L;
            objectStorageService.upload(key, is, contentLength, request.getContentType());
            return ResponseEntity.ok().build();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to write uploaded data: " + e.getMessage());
        }
    }

    public ResponseEntity<Void> handleLocalPresignedUpload(
            String key,
            long expires,
            String token,
            HttpServletRequest request) {
        return handleLocalPresignedUpload(key, expires, token, null, request);
    }

    /**
     * Local pre-signed download simulation endpoint (handles GET when running in LOCAL storage mode).
     */
    @GetMapping("/presigned/download")
    public ResponseEntity<Resource> handleLocalPresignedDownload(
            @RequestParam String key,
            @RequestParam long expires,
            @RequestParam(required = false) String token,
            @RequestParam(required = false) String sig) {
        String effectiveToken = token != null && !token.isBlank() ? token : sig;
        if (!localStorageService.validateToken("DOWNLOAD", key, expires, effectiveToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid or expired pre-signed download signature");
        }

        Resource resource = objectStorageService.loadAsResource(key);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + resource.getFilename() + "\"")
                .body(resource);
    }

    public ResponseEntity<Resource> handleLocalPresignedDownload(
            String key,
            long expires,
            String token) {
        return handleLocalPresignedDownload(key, expires, token, null);
    }

    /**
     * Public file streaming endpoint for public assets.
     */
    @GetMapping("/files/{*key}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Resource> getPublicFile(@PathVariable String key) {
        String normalizedKey = validateSafeKey(key);
        authorizeKeyAccess(normalizedKey);
        if (!objectStorageService.exists(normalizedKey)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found: " + normalizedKey);
        }

        Resource resource = objectStorageService.loadAsResource(normalizedKey);
        String contentType = determineContentType(normalizedKey);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + resource.getFilename() + "\"")
                .body(resource);
    }

    private String validateSafeKey(String rawKey) {
        if (rawKey == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Storage key is required");
        }
        String normalized = rawKey.replaceAll("^/+", "").trim();
        if (normalized.isEmpty() || normalized.contains("..") || normalized.contains("\\")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid storage key");
        }
        return normalized;
    }

    private void authorizeKeyAccess(String normalizedKey) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof User user)) {
            return;
        }
        String role = user.getRole() != null ? user.getRole().toLowerCase(Locale.ROOT) : "";
        if ("admin".equals(role) || "sub_admin".equals(role)) {
            return;
        }
        String lower = normalizedKey.toLowerCase(Locale.ROOT);
        if (lower.startsWith("public/") || lower.startsWith("avatars/") || lower.startsWith("thumbnails/") || lower.startsWith("badges/")) {
            return;
        }
        Matcher credMatcher = CREDENTIAL_KEY_PATTERN.matcher(lower);
        if (credMatcher.find()) {
            int ownerId = Integer.parseInt(credMatcher.group(1));
            if (!Integer.valueOf(ownerId).equals(user.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to credential document");
            }
            return;
        }
        Matcher courseMatcher = COURSE_KEY_PATTERN.matcher(lower);
        if (courseMatcher.find()) {
            int courseId = Integer.parseInt(courseMatcher.group(1));
            boolean associated = courseInstructorRepository != null
                    && courseInstructorRepository.existsByCourseIdAndInstructorId(courseId, user.getId());
            boolean enrolled = enrollmentRepository != null
                    && enrollmentRepository.existsByStudentIdAndCourseId(user.getId(), courseId);
            if (!associated && !enrolled) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Enrollment or instructor association required for course file");
            }
            return;
        }
        if (!"instructor".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient permissions to access storage object");
        }
    }

    private String determineContentType(String key) {
        String lower = key.toLowerCase();
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".m3u8")) return "application/vnd.apple.mpegurl";
        if (lower.endsWith(".ts")) return "video/MP2T";
        if (lower.endsWith(".mpd")) return "application/dash+xml";
        return "application/octet-stream";
    }
}
