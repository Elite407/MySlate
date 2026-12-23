# MySlate (Online Learning Platform) — Verified Bug Report

Audit of database seed/migrations, Spring Boot backend (`backend/`), Python AI microservice (`ai-service/`), React frontend (`frontend/slate-react/`), and Docker/CI/Ops configs after syncing latest upstream assets from [`Dhruvam1111/Online-Learning-Platform`](https://github.com/Dhruvam1111/Online-Learning-Platform), verified against the five seeded user personas (`admin@olp.com`, `sarah@instructor.com`, `james@instructor.com`, `alice@student.com`, `bob@student.com`).

Related reports and proof-of-work screenshots stored under `Documentation/`:
- NFR Execution Report & Screenshots: [`Documentation/testing-and-performance/NFR_Test_Report.md`](file:///d:/Project/MySlate/Documentation/testing-and-performance/NFR_Test_Report.md) (`Documentation/testing-and-performance/nfr-screenshots/`)
- End-to-End GUI Report: [`Documentation/testing-and-performance/GUI_Testing_Report.md`](file:///d:/Project/MySlate/Documentation/testing-and-performance/GUI_Testing_Report.md)
- Relational Schema Diagram: [`Documentation/architecture/RELATIONAL_SCHEMA.svg`](file:///d:/Project/MySlate/Documentation/architecture/RELATIONAL_SCHEMA.svg)

---

## Quick Persona Impact Summary

| Persona | Login ID | Most Critical Issues Affecting Flow |
| :--- | :--- | :--- |
| **Admin** | `admin@olp.com` | Owns courses 1 & 2 in `db/03-seed.sql` due to ID shift (`BUG-01`); Platform Settings & Retention UI controls do not affect runtime services (`BUG-18`); hard course delete fails FK constraints (`BUG-03`); `sortBy` 500s (`BUG-19`); cannot preview/download or approve/reject individual instructor credentials in Approvals dialog (`BUG-21`); fixed-coupon `NullPointerException` (`BUG-20`). |
| **Instructor** | `sarah@instructor.com` | Owns Python/ML/Spring Boot courses instead of Web Dev & Databases (`BUG-01`); can bypass admin approval and self-publish via `PATCH .../status` (`BUG-07`); Pricing breakdown shows `Tax (0.18%)` and mixes tax-inclusive vs tax-added models (`BUG-22`); UI allows 6–8 digit bank accounts rejected by backend (`BUG-23`); HLS segments 404 on synthesized streams (`BUG-24`); AI Copilot breaks if `app.ai.service-url` ends with `/synthesize` (`BUG-36`). |
| **Instructor** | `james@instructor.com` | Owns 0 courses and is accidentally enrolled as a student in courses 1 & 3 in `db/03-seed.sql` (`BUG-01`); same instructor bugs as Sarah (`BUG-07`, `BUG-22`, `BUG-23`, `BUG-24`, `BUG-36`). |
| **Student** | `alice@student.com` | Seeded in course 1 only instead of courses 1 & 3 (`BUG-01`); can enroll in any paid course free via API (`BUG-06`); free course checkout UI forces `₹499` (`BUG-25`); OTP error codes return HTTP 500 (`BUG-12`); password-reset / verify-email links are broken (`BUG-13`); renewal button disabled during 24h notice window (`BUG-29`). |
| **Student** | `bob@student.com` | Seeded in course 2 instead of course 1 (`BUG-01`); same student checkout, auth, completion, and UX issues (`BUG-06`, `BUG-10`, `BUG-12`, `BUG-13`, `BUG-25`, `BUG-26`, `BUG-28`). |

---

## 1. Seed Data, Database, Docker & Build Bugs

### BUG-01 [CRITICAL] Seed Script User-ID / Course-Ownership / Enrollment Off-by-One Mismatch
- **Where:** [03-seed.sql](file:///d:/Project/MySlate/db/03-seed.sql#L49-L103), [03-seed.sql](file:///d:/Project/MySlate/db/03-seed.sql#L165-L169)
- **Cause:** `INSERT INTO users` inserts 7 rows starting with `admin@olp.com` as ID `1`, `sarah@instructor.com` as ID `2`, `james@instructor.com` as ID `3`, `alice@student.com` as ID `4`, `bob@student.com` as ID `5`, `charlie@student.com` as ID `6`, and `pending@instructor.com` as ID `7`. Downstream inserts still follow outdated comment numbering (`1=Sarah, 2=James, 3=Alice, 4=Bob, 5=Charlie`).
- **Impact:**
  - `admin@olp.com` (ID `1`) owns courses `1` (*Web Development Fundamentals*) and `2` (*Introduction to Databases*).
  - `sarah@instructor.com` (ID `2`) owns courses `3`, `4`, and `5` (*Python*, *ML*, *Spring Boot*) instead of Web Dev & Databases.
  - `james@instructor.com` (ID `3`) owns **0** courses (only co-instructor on course `1`) and is enrolled as a **student** in courses `1` and `3`.
  - `alice@student.com` (ID `4`) is enrolled only in course `1`; `bob@student.com` (ID `5`) is enrolled in course `2` instead of course `1`; Charlie (`6`) has `0` enrollments.

### BUG-02 [CRITICAL] Destructive Flyway `V1` Migration Risk, Missing Flyway Config & Broken Local DB Credentials
- **Where:** [V1__baseline_schema.sql](file:///d:/Project/MySlate/backend/src/main/resources/db/migration/V1__baseline_schema.sql#L7-L30), [application.properties.example](file:///d:/Project/MySlate/backend/src/main/resources/application.properties.example#L19-L23), [application.properties](file:///d:/Project/MySlate/backend/src/main/resources/application.properties), [pom.xml](file:///d:/Project/MySlate/backend/pom.xml), [docker-compose.yml](file:///d:/Project/MySlate/docker-compose.yml#L11-L28)
- **Cause:** `pom.xml` includes `flyway-core` and `flyway-database-postgresql`. `V1__baseline_schema.sql` begins with `DROP TABLE IF EXISTS ... CASCADE;` on 24 core tables. `application.properties.example` sets `spring.flyway.baseline-on-migrate=true` with `spring.flyway.baseline-version=0`, so baselining an already-seeded database at `0` (such as Postgres initialized via `docker-compose.yml` running `01`/`02`/`03` SQL files) causes Flyway to run `V1` and drop existing tables/data. Meanwhile `application.properties` omits `spring.flyway.*` entirely (so Flyway runs by default unless `--spring.flyway.enabled=false` is passed).
- **Runtime Observation:** Attempting to boot the backend against the configured Neon DB currently fails with `PSQLException: ERROR: password authentication failed for user 'neondb_owner'` (SQLState `28P01`). Note also `docker-compose.yml` runs only `redis` and `db` without `backend`, `frontend`, or `ai-service` services.

### BUG-03 [HIGH] Hard Course Delete Fails Foreign Key Constraints on Paid Courses
- **Where:** [01-schema.sql](file:///d:/Project/MySlate/db/01-schema.sql#L494-L500), [AdminService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminService.java#L901-L912)
- **Cause:** `payments.course_id` (`L494`) and `instructor_earnings.course_id` (`L500`) define `REFERENCES courses(id)` without `ON DELETE CASCADE`, while `AdminService.deleteCourse` (`DELETE /api/admin/courses/{id}`) invokes `courseRepository.delete(course)` (hard delete) instead of soft-deleting (`is_deleted = true`).
- **Impact:** Deleting any course with payment or earning history fails with a PostgreSQL foreign-key constraint violation (`500`).

### BUG-04 [LOW] Spring Data Redis Repository Store-Assignment Warning Flood
- **Where:** [pom.xml](file:///d:/Project/MySlate/backend/pom.xml)
- **Cause:** `spring-boot-starter-data-redis` alongside Spring Data JPA triggers `Could not safely identify store assignment` warnings at startup across all 104 JPA repositories because no explicit store demarcation or JPA repository base package restriction is configured.

### BUG-05 [MEDIUM] Hardcoded Default Video Transcoder Webhook Secret
- **Where:** [VideoUploadService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/VideoUploadService.java#L51-L52), [SecurityConfig.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/SecurityConfig.java#L75)
- **Cause:** `@Value("${app.transcoder.webhook-secret:olp-transcoder-secret-2026}")` falls back to a public hardcoded secret while `/api/videos/webhook/**` is `.permitAll()`, allowing unauthenticated callers to spoof transcoding completion/failure webhooks if no override env var is supplied.

---

## 2. Critical Security, Authorization & Business-Logic Bugs

### BUG-06 [CRITICAL] Paid Course Paywall Bypass via Direct Enrollment Endpoint
- **Where:** [CourseCatalogService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCatalogService.java#L395-L425)
- **Cause:** `enrollCourse` (`POST /api/courses/{id}/enroll`) validates student role, published status, and enrollment limit, then immediately saves `new Enrollment(currentUser, course)` without verifying `course.isFree()`, `course.getPrice()`, `CoursePricingService`, or a settled `Payment`.
- **Impact:** Any student (`alice@student.com`, `bob@student.com`) can enroll in any paid course for free by calling `POST /api/courses/{id}/enroll` directly.

### BUG-07 [CRITICAL] Instructors Can Self-Publish Courses & Bypass Admin Review
- **Where:** [InstructorCourseService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/InstructorCourseService.java#L908-L947)
- **Cause:** `updateCourseStatus` (`PATCH /api/instructor/courses/{courseId}/status`) blocks `PENDING_REVIEW` courses and routes `UNPUBLISHED` / `ARCHIVED`, but allows transitioning directly to `PUBLISHED` (`course.setStatus(newStatus)`) without admin review.
- **Impact:** Any active instructor can promote a `DRAFT`, `CHANGES_REQUESTED`, or `REJECTED` course straight to `PUBLISHED` in the live student catalog.

### BUG-08 [CRITICAL] Unauthenticated Storage File Exposure & Presigned Download IDOR
- **Where:** [SecurityConfig.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/SecurityConfig.java#L76), [StorageController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/StorageController.java#L54-L63), [StorageController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/StorageController.java#L127-L139)
- **Cause:**
  - `SecurityConfig.java:76` sets `/api/storage/files/**` and `/api/storage/presigned/**` to `.permitAll()`.
  - `StorageController.getPublicFile` (`GET /api/storage/files/{*key}`) streams any stored object key without authentication or path prefix restrictions.
  - `StorageController.generatePresignedDownloadUrl` (`GET /api/storage/presigned-download-url`) issues signed download URLs for any arbitrary `key` without checking enrollment or ownership.
- **Impact:** Private materials, student submissions, or uploaded instructor documents can be accessed by guessing or enumerating storage keys.

### BUG-09 [HIGH] Exam & Assignment Endpoints Leak Draft/Cancelled Content to Students
- **Where:** [ExamController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/ExamController.java#L120-L127), [ExamService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/ExamService.java#L336-L349), [AssignmentService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AssignmentService.java#L217-L232)
- **Cause:**
  - `GET /api/courses/{courseId}/exams` has no `@PreAuthorize` guard, and `ExamService.getCourseExams` only runs `verifyCourseAssociation` when the caller is an `"instructor"`. Students (even non-enrolled) receive every exam in the course, including `DRAFT` and `CANCELLED` exams.
  - `AssignmentService.getAssignment` (`GET /api/assignments/{assignmentId}`) checks enrollment for students (`L226`) but fails to reject `DRAFT` or `ARCHIVED` assignments (`getCourseAssignments` filters to `PUBLISHED`, `getAssignment` does not).

### BUG-10 [HIGH] Client-Trusted Subscription Total & Broken 24-Hour Advance Renewal Window
- **Where:** [PaymentSubscriptionService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/PaymentSubscriptionService.java#L38-L52), [PaymentSubscriptionService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/PaymentSubscriptionService.java#L165-L186), [SubscriptionsPanel.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/pages/SubscriptionsPanel.jsx#L65-L80)
- **Cause:**
  - `create(...)` (`L50-51`) accepts client-supplied `customTotalAmount` when `> 0` instead of computing `monthlyPrice * duration` server-side; it also omits `c.isDeleted()` checks (`L43`) and creates only an audit record (`L82`) with no initial payment or course `Enrollment`.
  - `approve(...)` (`L174`) rejects approval while `Instant.now().isBefore(due)` (`due = now + 30 days`) or before `notifiedAt + 24h`, and `SubscriptionsPanel.jsx:80` disables `"Review renewal"` whenever `!due`. This contradicts the 24-hour pre-due approval notice and delays renewal if `prepareNotices()` runs late.

### BUG-11 [MEDIUM] Sub-Admin RBAC Mismatch Across SecurityConfig & Controllers
- **Where:** [SecurityConfig.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/SecurityConfig.java#L78), [SecurityConfig.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/SecurityConfig.java#L89), [AdminRoleController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/AdminRoleController.java)
- **Cause:** `SecurityConfig:89` permits both `admin` and `sub_admin` on `/api/admin/**`, whereas `AdminRoleController` (`/api/admin/roles/**`, overlapping routes in `AdminController`) restricts methods to `hasRole('admin')`, and `SecurityConfig:78` restricts `/api/payments/admin/**`, `/api/payments/coupons/admin/**`, and `/api/payments/instructor/admin/**` exclusively to `hasRole("admin")`. Sub-admins receive `403 Forbidden` when using those admin UI tabs.

---

## 3. Authentication, OTP, Recovery & Exception Handling Bugs

### BUG-12 [CRITICAL] Unhandled OTP Exceptions Return HTTP 500 Instead of 4xx
- **Where:** [GlobalExceptionHandler.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/exception/GlobalExceptionHandler.java#L107-L120), `OtpInvalidException.java`, `OtpExpiredException.java`, `TooManyOtpAttemptsException.java`, `OtpAuthService.java`
- **Cause:** `OtpInvalidException`, `OtpExpiredException`, and `TooManyOtpAttemptsException` extend `RuntimeException` with no `@ResponseStatus` and have no `@ExceptionHandler` in `GlobalExceptionHandler`.
- **Impact:** Entering a wrong OTP, expired OTP, or exceeding OTP attempt limits hits the catch-all handler (`L111`) and returns HTTP `500` `"An unexpected internal server error occurred. Reference ID: ..."`.

### BUG-13 [HIGH] Email Verification & Password Reset Email Link Flows Are Broken End-to-End
- **Where:** [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L145-L151), [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L220-L231), [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L315), [AdminService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminService.java#L301), [AuthController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/AuthController.java#L94-L98), [App.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/App.jsx#L14-L39), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L95-L118), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L325)
- **Cause:**
  - **Password reset link:** `AuthService.forgotPassword` (`L315`) and `AdminService.triggerPasswordReset` (`L301`) email `http://localhost:8080/api/auth/password-reset/confirm?token=...`. `AuthController` (`L94`) only maps `@PostMapping("/password-reset/confirm")` with a JSON `@RequestBody` (no `@GetMapping`), so clicking the link in a browser sends `GET`, triggering an unhandled `HttpRequestMethodNotSupportedException` -> HTTP `500`. Neither `App.jsx` nor `SignInPage.jsx` consumes a URL reset token.
  - **Email verification link:** `AuthService.register` (`L146-151`) logs `http://localhost:8080/api/auth/verify-email?token=...` (returning raw JSON when clicked, not calling `emailService`). `SignInPage.jsx:96` looks for `#verify-email?token=...` in `window.location.hash`, which `App.jsx:29-38` falls into `else -> 'home'` (`LandingPage`). Additionally, `AuthService.verifyEmail` (`L220-231`) does not persist any `emailVerified` column in `users` and returns an instructor-only message even for students.

### BUG-14 [HIGH] Case-Sensitive Duplicate Email Check Causes HTTP 500 on Signup
- **Where:** [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L102), [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L121), [UserRepository.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/repository/UserRepository.java#L27)
- **Cause:** `register` calls case-sensitive `userRepository.existsByEmail(request.getEmail())`, then normalizes `request.getEmail().toLowerCase().trim()` before saving (`L121`). Submitting `Alice@student.com` passes `existsByEmail`, collides with Postgres unique index on `users.email`, and throws an unhandled `DataIntegrityViolationException` -> HTTP `500` instead of `409`.

### BUG-15 [HIGH] Pending Instructors Receive Active JWT on Signup; Google Auth Omits Account Status
- **Where:** [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L113), [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L155), [AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java#L285-L290)
- **Cause:** `register` sets `"pending"` for instructors yet still mints and returns an `ACCESS` JWT (`L155`), even though `login` and `JwtAuthenticationFilter` reject `"pending"` accounts with `403`. Separately, `loginOrRegisterWithGoogle` (`L285-290`) builds `UserResponse` using the 4-argument constructor, leaving `accountStatus` `null`.

### BUG-16 [MEDIUM] Auth Rate Filter Skips `/login` & `/register` and Returns HTML 429
- **Where:** [AuthRateFilter.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/AuthRateFilter.java)
- **Cause:** `AuthRateFilter` applies only to OTP endpoints (leaving `/api/auth/login` and `/api/auth/register` unthrottled) and invokes `response.sendError(429, ...)` instead of returning JSON matching `ErrorResponse`.

### BUG-17 [MEDIUM] Stale `UserSecurityIdentityCache` After OTP Phone/Password Updates
- **Where:** `OtpAuthService.java`
- **Cause:** Password reset / phone verification updates in `OtpAuthService` do not evict cached user security records from `UserSecurityIdentityCache`.

---

## 4. Admin Portal & Governance Bugs

### BUG-18 [HIGH] Admin Platform Settings, Integration Toggles & Retention Policies Have Zero Runtime Effect
- **Where:** [AdminPlatformConfigService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminPlatformConfigService.java#L28-L39), [AdminPlatformConfigService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminPlatformConfigService.java#L73-L290), [CertificatePdfService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CertificatePdfService.java#L99), [StudentAiLearningService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/StudentAiLearningService.java), [StudentGamificationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/StudentGamificationService.java)
- **Cause:** `PlatformSettingRepository` and `IntegrationConfigRepository` are referenced **only** inside `AdminPlatformConfigService`. No other service or controller reads them:
  - Disabling `AI study assistant` or `Points, streaks and badges` in Admin (**Platform & audit -> Settings**) does not disable `StudentAiLearningService` or `StudentGamificationService`.
  - Changing `Certificate issuer name` does not change issued PDFs because `CertificatePdfService.java:99` hardcodes `"Focotech Learning Platform"`.
  - Integration configs and health checks (`checkIntegrationHealth` `L205`) only verify whether `endpointUrl` starts with `http://` or `https://` without testing real services or gating runtime providers.
  - Data-retention periods (`retention.*`) have no `@Scheduled` enforcement job (platform `@Scheduled` tasks only run notices, reconciliation, question escalation, scheduled releases, and exam timeouts).

### BUG-19 [MEDIUM] Unvalidated `sortBy` Parameter Triggers HTTP 500 in Admin Lists
- **Where:** [AdminService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminService.java#L324-L326), [AdminService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminService.java#L546-L548)
- **Cause:** `getUsers` (`GET /api/admin/users`) and `getCourses` (`GET /api/admin/courses`) pass arbitrary `sortBy` directly into `Sort.by(sortBy)` without an allowed-property whitelist, causing `PropertyReferenceException` -> HTTP `500`.

### BUG-20 [MEDIUM] Fixed-Amount Coupon `NullPointerException` & Admin Form Silent Cap
- **Where:** [CouponService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CouponService.java#L64-L71), [PricingPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/admin/pages/PricingPage.jsx#L129-L152)
- **Cause:**
  - `CouponService.validateAndApply` (`L64`) calls `coupon.getDiscountPercentage().divide(...)` **before** checking `coupon.getFixedDiscountAmount() != null` (`L65`), throwing `NullPointerException` (`500`) whenever a fixed-amount coupon has `discountPercentage == null`.
  - `CouponDialog` (`PricingPage.jsx:129, 139, 152`) initializes `discountPercentage: 20` and `maxDiscountAmount: 200` even for `fixed` coupons and submits both fields, silently capping fixed discounts above `₹200` at `₹200` (`CouponService.java:69-70`).

### BUG-21 [MEDIUM] Admin Cannot Open/Download or Verify/Reject Instructor Credentials in UI
- **Where:** [ApprovalsPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/admin/pages/ApprovalsPage.jsx#L55-L66)
- **Cause:** `CredentialsDialog` only displays `originalFileName`, `documentType`, `uploadedAt`, and `status`. Admin cannot download/view the credential document or mark individual credentials verified/rejected before approving an instructor.
- **Note:** `ApprovalsPage.jsx:27` also tells admins *"New instructor sign-ups appear here after they verify their email"*, even though email verification is not persisted (`BUG-13`).

---

## 5. Instructor Portal & Financial / Streaming Bugs

### BUG-22 [HIGH] Contradictory Tax Models (Tax-Inclusive Policy vs Tax-Added Catalog) & `0.18%` UI Display Bug
- **Where:** [CoursePricingService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CoursePricingService.java#L124-L135), [PaymentPolicyService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/PaymentPolicyService.java#L10), [PaymentPolicyController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/PaymentPolicyController.java#L55), [CourseManagementPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/instructor/pages/CourseManagementPage.jsx#L449)
- **Cause:**
  - `PaymentPolicyService` and `PaymentPolicyController.quote` (`"taxInclusive": true`, shown as *"Tax included"* in Admin `PricingPage.jsx:55`) treat the configured course price as tax-inclusive, whereas `CoursePricingService.calculatePricing` (`L132-135`, surfaced via `CourseCatalogService:297-299`) adds tax **on top** (`discountedPrice + discountedPrice * taxRate`).
  - `CourseManagementPage.jsx:449` renders `Tax (${Number(p.taxRate)}%)` without multiplying decimal `0.18` (`CoursePricingService:129`) by `100`, displaying **`Tax (0.18%)`** instead of `Tax (18%)`.

### BUG-23 [MEDIUM] Payout Bank Account Number Length Mismatch (Frontend 6–18 vs Backend 9–18 Digits)
- **Where:** [AnalyticsEarningsPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/instructor/pages/AnalyticsEarningsPage.jsx#L320), [InstructorPayoutAccountService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/InstructorPayoutAccountService.java#L39)
- **Cause:** Frontend `PayoutAccountDialog` accepts `/^\d{6,18}$/`, while backend `BANK_ACCOUNT_PATTERN` requires `^[0-9]{9,18}$`, rejecting valid 6–8 digit inputs with a 400 error from the server.

### BUG-24 [MEDIUM] Synthesized HLS Streams Fail on Segment Requests & Leak Without Auth
- **Where:** [MediaStreamController.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/controller/MediaStreamController.java#L44-L96), [SecurityConfig.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/security/SecurityConfig.java#L76)
- **Cause:** When an upload lacks pre-transcoded segments on disk, `streamHls` dynamically writes `master.m3u8` and `stream_720p.m3u8` pointing to `segment_000.ts`, which throws `404 Not Found` (`L95`) when requested. In addition, `/media/**` and `/api/media/**` are `.permitAll()` in `SecurityConfig:76`, bypassing enrollment verification if `uploadId` is known.

---

## 6. Student Portal, Checkout & Course UX Bugs

### BUG-25 [HIGH] Free Courses Forced Through ₹499 Checkout Modal in Student Portal
- **Where:** [StudentPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/StudentPortal.jsx#L44-L48), [RazorpayPaymentModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/RazorpayPaymentModal.jsx#L36-L42), [RazorpayPaymentModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/RazorpayPaymentModal.jsx#L110-L114)
- **Cause:**
  - `StudentPortal.startEnrollment` unconditionally calls `setPaymentCourse(...)` and opens `RazorpayPaymentModal` even when `price.amount` is `0`.
  - `RazorpayPaymentModal.parseNumericPrice(p)` (`L36-42`) coerces `!p` or `num <= 0` (including `0`) into `499.0`, charging `₹499` in the checkout modal for free courses.
  - Meanwhile, the modal `useEffect` (`L110-114`) re-runs `initCheckout()` on `[safeCourseId, basePrice, useWallet, appliedCoupon, displayCurrency]` changes, churning order cancellations/creations whenever coupon or wallet state changes.

### BUG-26 [MEDIUM] Certificate Lesson Completion Ignores Modules/Lessons Whenever Legacy Lectures Exist
- **Where:** [CourseCompletionService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCompletionService.java#L371-L403)
- **Cause:** `evaluateLessonCompletion` uses `if (!lectures.isEmpty())` to evaluate ONLY `lectures` (`lecture_progress`), ignoring all `course_modules -> course_sections -> lessons` (`lesson_progress`) for that course; it falls back to `lessons` only when `lectures` is completely empty. Any course combining at least one legacy `Lecture` with curriculum `Lessons` calculates inaccurate completion percentages.

### BUG-27 [MEDIUM] Fake 4.8 Default Rating, Full-Table Fallback on Empty Search & Unused Snapshot Cache
- **Where:** [CourseCatalogService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCatalogService.java#L159-L170), [CourseCatalogService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCatalogService.java#L277), [CourseCatalogService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCatalogService.java#L347)
- **Cause:**
  - Courses with 0 reviews return a hardcoded `4.8` star rating (`L277`, `L347`).
  - `getPublishedCourses` (`L159`) falls back to `courseRepository.findAll()` whenever `findPublishedCourses` returns an empty list, loading the entire `courses` table in memory on every zero-match search.
  - `CatalogSnapshotProvider` exists in the codebase but is unused by `CourseCatalogService`.

### BUG-28 [MEDIUM] CourseModal Mock Fallback, Placeholder Metadata & Stale Average Rating
- **Where:** [CourseModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/CourseModal.jsx#L111-L138), [CourseModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/CourseModal.jsx#L151-L155), [CourseModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/CourseModal.jsx#L222-L226)
- **Cause:**
  - Hardcodes `badge: 'Database Course'`, `category: 'Live Curriculum'`, `level: 'All Levels'`, and fake `hours: (lectures.length || 4) * 2 Hours` / `4 Lessons` even when a live course has `0` lectures (`L116-124`).
  - Allows fake mock enrollment (`setEnrolled(true)`) if `dbCourse` is missing (`L151-155`), and `handleAddReview` increments `totalReviews` without updating `averageRating` (`L222-226`).

### BUG-29 [MEDIUM] Subscription Renewal Button Disabled During the 24-Hour Advance Notice Window
- **Where:** [SubscriptionsPanel.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/pages/SubscriptionsPanel.jsx#L65-L80)
- **Cause:** UI copy promises *"You get a notice 24 hours before a renewal is due"*, but the `"Review renewal"` button enforces `disabled={busy || !s.notice || !due}` where `due = s.nextRenewalAt && new Date(s.nextRenewalAt) <= new Date()` (coupled with `PaymentSubscriptionService.approve` `L174`), preventing students from approving renewals ahead of the due timestamp.

---

## 7. Frontend Auth UX, Routing, Code Quality & Branding Bugs

### BUG-30 [MEDIUM] `SignInPage` Unwired "Keep me signed in" Checkbox & Leaked Cooldown Timer
- **Where:** [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L66), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L80-L91), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L230), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L409)
- **Cause:** `rememberMe` (`L66`, `L409`) is never passed to `login(email, password)` (`L230`) or `AuthContext`, so sessions always persist in `localStorage`. `startCooldown` (`L82`) registers a `setInterval` with no unmount cleanup.

### BUG-31 [MEDIUM] Unverified Cached Reload Session & Over-Broad Global 401 Wipe
- **Where:** [AuthContext.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/context/AuthContext.jsx#L41), [api.js](file:///d:/Project/MySlate/frontend/slate-react/src/services/api.js#L33-L42)
- **Cause:** `AuthContext` only validates JWT via `/auth/me` when `token && !user`, skipping validation on page reload whenever `olp_user` exists in `localStorage`. Meanwhile `api.js` global 401 interceptor only skips `/auth/login` and `/auth/register`, clearing session state and redirecting to `#signin` if a 401 is returned from `/auth/google`, `/auth/password-reset/**`, or OTP endpoints.

### BUG-32 [MEDIUM] Student & Instructor Sign-Out Strands Users on `#dashboard`; Public Payment Simulation Floating Link
- **Where:** [StudentPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/StudentPortal.jsx#L113-L124), [InstructorPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/instructor/InstructorPortal.jsx#L74-L82), [App.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/App.jsx#L118)
- **Cause:** Both portals call `logout()` directly on Sign out without calling `onNavigateHome`, leaving signed-out users on `#dashboard` displaying `"Please sign in to access your portal."` Separately, `App.jsx:118` renders a floating `"Payment simulation"` (`href="#payments"`) button on the Landing Page for any authenticated user regardless of role.

### BUG-33 [LOW] Hardcoded Legacy `"Focotech"` Branding Across Portals, Landing Page, Emails, Render & PDFs
- **Where:** [index.html](file:///d:/Project/MySlate/frontend/slate-react/index.html#L7), [LandingPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/landing/LandingPage.jsx#L49), [SignInPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/SignInPage.jsx#L294), [StudentPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/StudentPortal.jsx#L89), [InstructorPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/instructor/InstructorPortal.jsx#L56), [AdminPortal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/admin/AdminPortal.jsx#L56), [AdminOverviewPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/admin/pages/AdminOverviewPage.jsx#L33), [PeoplePage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/admin/pages/PeoplePage.jsx#L119), [RazorpayPaymentModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/RazorpayPaymentModal.jsx#L422), [CertificatePdfService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CertificatePdfService.java#L99), [TransactionalEmailTemplates.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/TransactionalEmailTemplates.java#L71), [application.properties.example](file:///d:/Project/MySlate/backend/src/main/resources/application.properties.example#L57), [render.yaml](file:///d:/Project/MySlate/render.yaml#L36)
- **Cause:** Platform UI, document `<title>`, email templates, `MAIL_FROM_NAME`, PDF author metadata, and sample admin/student components still display `"Focotech"` instead of MySlate / Online Learning Platform.

### BUG-34 [LOW] Print Receipt `window.onload` Race
- **Where:** [BillingPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/pages/BillingPage.jsx#L85-L95)
- **Cause:** `BillingPage.jsx:91` attaches `win.onload = () => win.print()` to `about:blank` before setting `win.location.href = url` (a `blob:` URL), where navigating replaces the initial window listener in browsers before triggering print.
- **Note:** Empty backend `catch` blocks previously grouped under `BUG-34` are now tracked separately as **`BUG-39`** (#22).

### BUG-39 [LOW] Empty Catch Blocks Swallowing Backend Exceptions
- **Where:** [CourseCatalogService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CourseCatalogService.java#L218-L251), [PaymentSubscriptionService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/PaymentSubscriptionService.java#L104), `InstructorRosterService.java`, `InstructorEarningsSummaryService.java`, `InstructorMissedTopicsService.java`, `InstructorPerformanceExportService.java`, `ExamService.java`, `ExamActivityLogService.java`, `VideoStorageService.java`, `VideoTranscodeService.java`
- **Cause:** 21 empty `catch` blocks across the listed backend services silently drop errors without logging or surfacing diagnostics. (Split out from `BUG-34` to resolve the #18 vs #22 numbering clash.)

---

## 8. Newly Synced AI Microservice, Docker & CI/CD Coverage Bugs

### BUG-35 [CRITICAL] `backend/.dockerignore` Exposes Local `application.properties` Secrets to Docker Builds
- **Where:** [backend/.dockerignore](file:///d:/Project/MySlate/backend/.dockerignore), [backend/Dockerfile](file:///d:/Project/MySlate/backend/Dockerfile#L22-L25)
- **Cause:** `backend/.dockerignore` excludes `.env` and `application-*.properties`, but does **not** exclude `application.properties` (`src/main/resources/application.properties`). `backend/Dockerfile` runs `COPY src ./src` before checking `[ ! -f src/main/resources/application.properties ]`, so any local `docker build` copies live database credentials and JWT secrets from `backend/src/main/resources/application.properties` directly into `app.jar`. When `application.properties` is absent (CI builds), `Dockerfile` copies `application.properties.example`, triggering Flyway `baseline-version=0` against seeded databases (`BUG-02`).

### BUG-36 [HIGH — RESOLVED IN PHASE 3] `app.ai.service-url` Contract Conflict Between `LlmOrchestrationService` & `FlaskInstructorAiClient`
- **Where:** [LlmOrchestrationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/LlmOrchestrationService.java#L39-L50), [LlmOrchestrationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/LlmOrchestrationService.java#L79), [LlmOrchestrationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/LlmOrchestrationService.java#L380-L385), [FlaskInstructorAiClient.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/FlaskInstructorAiClient.java#L47-L51), [FlaskInstructorAiClient.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/FlaskInstructorAiClient.java#L95-L99), [FlaskInstructorAiClient.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/FlaskInstructorAiClient.java#L344-L350), [render.yaml](file:///d:/Project/MySlate/render.yaml#L14-L59)
- **Cause:**
  - `LlmOrchestrationService` binds `@Value("${app.ai.service-url:http://localhost:8000/synthesize}")` (expecting the `/synthesize` endpoint path) and posts straight to `aiServiceUrl` in `executePythonSynthesizer` (`L79`), using `new RestTemplate()` with no timeouts configured (`L50`).
  - `FlaskInstructorAiClient` binds `@Value("${app.ai.service-url:http://localhost:8000}")`, only strips a trailing slash in `normalizeBaseUrl`, and appends `/instructor/suggest-questions` / `/instructor/performance-summary`.
  - Any single non-default `app.ai.service-url` setting breaks one client: `http://ai-service:8000` makes `LlmOrchestrationService.generateSynthesis` POST to `/` (`405`), while `http://ai-service:8000/synthesize` makes `FlaskInstructorAiClient` POST to `/synthesize/instructor/...` (`404`). Additionally, `render.yaml` deploys neither `ai-service` nor an `APP_AI_SERVICE_URL` variable.

### BUG-37 [HIGH — RESOLVED IN PHASE 3] AI Microservice Unauthenticated Endpoints, Invalid Gemini 3.x Model Names & Raw Exceptions
- **Where:** [app.py](file:///d:/Project/MySlate/ai-service/app.py#L41-L216), [gemini_rotator.py](file:///d:/Project/MySlate/ai-service/gemini_rotator.py#L15-L22), [gemini_rotator.py](file:///d:/Project/MySlate/ai-service/gemini_rotator.py#L63-L75), [synthesizer.py](file:///d:/Project/MySlate/ai-service/synthesizer.py#L96-L185)
- **Cause:**
  - `GeminiKeyRotator.FALLBACK_MODELS` (`L15-22`) hardcodes non-existent Gemini 3.x identifiers (`gemini-3.8-flash` through `gemini-3.1-flash-lite`), causing live API requests to iterate and fail `404` across every model/key while sleeping `1s` per retry (exceeding `FlaskInstructorAiClient`'s `4800 ms` read timeout). Meanwhile `synthesizer.py:169` targets `gemini-1.5-pro` with the API key in the query string and silently falls back to stub text on exceptions (`L111-113`, `L133-134`).
  - `ai-service/app.py` binds all routes on `0.0.0.0:8000` with no authentication/shared secret, performs unchecked `int(data.get("topK") or 5)` casting on `/search/semantic` (`L118`, crashing with `500` on invalid input or allowing unbounded `topK`), and leaks raw `str(e)` errors (`L52`, `L192`, `L212`).

### BUG-38 [MEDIUM] Payment Coverage Check Gate Fails Due to JaCoCo `com/olp/config/**` Exclusion
- **Where:** [check-payment-coverage.py](file:///d:/Project/MySlate/backend/scripts/check-payment-coverage.py#L4-L17), [pom.xml](file:///d:/Project/MySlate/backend/pom.xml#L173-L179)
- **Cause:** `check-payment-coverage.py` asserts presence in `jacoco.xml` for `PaymentAdminAuditConfig`, `PaymentAdminResponseAudit`, `PaymentScheduling`, and `PaymentAccessEvidenceConfig` (all located in `backend/src/main/java/com/olp/config/`), whereas `backend/pom.xml:177` excludes `com/olp/config/**` from JaCoCo reporting. Running `python backend/scripts/check-payment-coverage.py` after `mvn test -B` fails with `AssertionError: Missing coverage classes`.

---

## 9. Phase 3.5 Audit Findings (Resolved Across PRs #13–#15, #24–#27)

### BUG-40 [CRITICAL — RESOLVED IN PR #13] Undeployable `ai-service` & Silent Java Classifier Fallback
- **Cause:** `ai-service/` lacked a `Dockerfile` and `render.yaml` service entry, so production diagnosis silently fell back to a weaker Java copy via `log.debug`.
- **Fix:** Added `ai-service/Dockerfile`, `gunicorn.conf.py`, `olp-ai-service` in `render.yaml`, `WARN` fallback logs, and Micrometer `ai.service.fallback` counters (`3deeddf`).

### BUG-41 [CRITICAL — RESOLVED IN PR #13 & PR #15] Fail-Open `X-AI-Service-Token` Auth & Replayable Static Tokens
- **Cause:** Blank `AI_SERVICE_SECRET` returned `True` (`AUTH_NOT_CONFIGURED`) and v1 tokens lacked nonce/body-hash binding.
- **Fix:** Inverted auth to fail closed (startup check in `gunicorn.conf.py`), removed static tokens, and upgraded to v2 nonce + SHA-256 body-hash HMAC with a 60s window (`3deeddf`, `cb11d24`).

### BUG-42 [CRITICAL — RESOLVED IN PR #14] Missing `'parent'` Role in `chk_users_role` & Course-Coupled Subscriptions
- **Cause:** `ddl-auto=validate` ignores CHECK constraints, so the first `parent` sign-up would fail at `INSERT`; `PaymentSubscriptionService` required `course_id`.
- **Fix:** Added `V19__parent_child_learners.sql` (`parent` role, `RoleConstraintGuard`, zero-PII `child_profiles`, `family_subscriptions`, `subtopics.band`) (`2f91d9d`).

### BUG-43 [HIGH — RESOLVED IN PR #13] Gemini Retry Loop Exceeded Java `<= 5s` Budget
- **Cause:** `GeminiKeyRotator` reused full `4500ms` timeouts per retry and reconstructed clients per attempt, while `connect + read` reached `6800ms`.
- **Fix:** Remaining-budget per-attempt timeout inside `3500ms` Python / `5s` total Java budget, cached clients, and skipped rejected keys (`3deeddf`).

### BUG-44 [HIGH — RESOLVED IN PR #14] Peer Leaderboards Defaulted to Enabled Globally
- **Cause:** `CourseGamificationRule.leaderboardEnabled` defaulted to `TRUE` with no platform COPPA kill switch.
- **Fix:** Flipped default to `FALSE` and enforced `gamification.leaderboard_enabled = false` in `V19` (`2f91d9d`).

### BUG-45 [HIGH — RESOLVED IN PR #15] Child Distress Language Routed to Off-Topic Reply Without Escalation
- **Cause:** Phrases like `"nobody loves me"` or `"want to die"` fell through to `"stick to math"` with no alert or session pause.
- **Fix:** Added `CHILD_DISTRESS` detection before injection/off-topic checks, warm reply, `child_safety_events` category-only alert, and `V20` `PAUSED` session status (`cb11d24`).

### BUG-46 [HIGH — RESOLVED IN PR #15] Single-Char Spoiler Gate & Unvalidated Child-Visible `diagnosedReason` / Prompts
- **Cause:** `len(ans) >= 2` skipped single-digit/letter answers; `diagnosedReason` exposed target words directly to children; `correct_answer` and `skill_name` bypassed prompt scrubbing; international phones (`+91 98765 43210`) missed redaction.
- **Fix:** Removed `len >= 2` gate, split `diagnosedReason` to parent-only endpoints, scrubbed all prompt inputs, and added age-band reading-level caps and international phone patterns (`cb11d24`).

### BUG-47 [HIGH — RESOLVED IN PR #24] Adult-Calibrated Mastery, Single-Correct Isolation Exit & Session-Global Miss Counter
- **Cause:** Flat `theta_0 = 0`, single `P* = 0.70`, session-global miss counter isolating wrong skills, 1-correct exit allowing lucky guesses, unused `responseSeconds` / `Subtopic.parent` / `findNeighbors`, and wrong `avgSeconds` denominator.
- **Fix:** Added `K3TuningProperties`, developmental priors, band `P*`, per-skill miss streaks, 2-correct + latency + hysteresis exit, `RAPID_GUESS`/`FATIGUE`/`CAREFUL` evidence classes, retrievability-weighted spacing, 0–3 remediation ladder, `CONFIDENCE_RESTORE`, `@Version` lock, and `V21` (`beb2daa`).

### BUG-48 [HIGH — RESOLVED IN PR #25 / PR #26] Classifier Algebraic Collisions, Missing Correctness Guard & Phonics/Math Gaps
- **Cause:** `42 - 17 -> 35` collided two bugs; correct answers returned `ARITHMETIC_COMPUTATION_SLIP`; `102 - 17 -> 95` misdiagnosed; `school -> skool` emitted a `ch` hint; unanchored arithmetic regex parsed `"Unit 2 - 1"`; `×`/`÷`, word problems, and vowel teams lacked rules.
- **Fix:** Built shared `k3-misconception-rules.v1.json` + 44-fixture parity suite (`eval/datasets/k3-classifier-fixtures.jsonl`), digit-vector place-value trace simulators, `AMBIGUOUS_REGROUPING` + `V22` `/probe` endpoint, grapheme-aware spelling, and versioned cache keys (`bc1c545`).

### BUG-49 [HIGH — RESOLVED IN PR #27] Missing Banded K–3 Seed Data Blocked `/api/slate/sessions`
- **Cause:** `startChildSession` requires `subtopics.band IS NOT NULL`, which no migration or seed created.
- **Fix:** Added idempotent `V23__seed_k3_arithmetic.sql` mirrored in `db/03-seed.sql` (11 banded skills, `parent_id` links, 44 tagged questions) with `K3ArithmeticSeedTest` (`5f6121c`).

### BUG-50 [MEDIUM — RESOLVED IN PR #27] Python `ai-service` Tests Not Executed in CI
- **Cause:** `.github/workflows/ci.yml` ran backend, frontend, Docker, and Gitleaks jobs only, leaving the 87 Python tests (including rule-table parity) unverified in CI.
- **Fix:** Added required `ai-service-tests` job (Python 3.12) wired into `quality-gate` (`5f6121c`).

---

## 10. Option B Resolution Status (`main @ e0c0c51`)

Summary of `BUG-01`–`BUG-39` plus the three high/critical defects caught during PRs `#48`–`#50`. Existing sections 1–9 above are preserved as the historical audit baseline. (`BUG-40`–`BUG-50` were resolved in Phase 3.5; see Section 9.)

### A. `BUG-01`–`BUG-39` Status Table

| ID | Severity | Area | Status (`e0c0c51`) | PR / Commit / Evidence |
| :--- | :--- | :--- | :--- | :--- |
| `BUG-01` | CRITICAL | Seed user-ID / course ownership shift | **Resolved** | `PR #9` (`fb87535`) — aligned IDs in `db/03-seed.sql`. |
| `BUG-02` | CRITICAL | Destructive Flyway `V1` / Compose init conflict / Neon creds | **Resolved (Compose/CI); Live Neon Ops Pending** | `PR #9` (`fb87535`), `PR #35` (`6edbd39`, removed duplicate `db/0*.sql` init mount in Compose), Flyway `V1`–`V25` verified in CI. Live Neon password/Flyway verification tracked in pilot runbook. |
| `BUG-03` | HIGH | Hard course delete FK failure | **Resolved** | `PR #9` (`fb87535`) — `AdminService.deleteCourse` soft-deletes (`is_deleted = true`). |
| `BUG-04` | LOW | Spring Data Redis repository store-assignment startup warnings | **Open (Low / Non-blocking)** | No explicit `@EnableJpaRepositories` / `@EnableRedisRepositories` split added; harmless log noise at boot. |
| `BUG-05` | MEDIUM | Hardcoded default video transcoder webhook secret | **Resolved** | `PR #9` (`fb87535`) — fail-closed webhook secret handling. |
| `BUG-06` | CRITICAL | Paid course paywall bypass via direct `/enroll` | **Resolved** | `PR #9` (`fb87535`) — enrollment checks free/paid & payment status. |
| `BUG-07` | CRITICAL | Instructors self-publishing courses | **Resolved** | `PR #9` (`fb87535`) — blocked direct transition to `PUBLISHED`. |
| `BUG-08` | CRITICAL | Unauthenticated storage file exposure & presigned IDOR | **Hardened (Verify Signed Endpoints)** | `PR #9` (`fb87535`); `SecurityConfig.java:82` requires `.authenticated()` on `/media/**`, `/api/media/**`, `/api/storage/files/**`, `/api/storage/presigned-download-url`. Note: `/api/storage/presigned/upload` and `/api/storage/presigned/download` remain `.permitAll()` (`SecurityConfig.java:81`) for signature-gated presigned access. |
| `BUG-09` | HIGH | Draft/cancelled exams & assignments leaked to students | **Resolved** | `PR #9` (`fb87535`) — published-only filtering & enrollment checks. |
| `BUG-10` | HIGH | Client-trusted subscription total & 24h renewal window | **Resolved** | `PR #9` / `PR #10` — `PaymentSubscriptionService.create` computes totals server-side (`line 50`); `approve` opens inside `due.minus(1, ChronoUnit.DAYS)`. |
| `BUG-11` | MEDIUM | `sub_admin` RBAC mismatch on roles & `/api/payments/admin/**` | **Open (Legacy MOOC Frozen)** | `SecurityConfig.java:97` allows `admin`/`sub_admin` on `/api/admin/**`, while `AdminRoleController` and `/api/payments/admin/**` stay `hasRole('admin')` (least-privilege separation; MOOC surface frozen). |
| `BUG-12` | CRITICAL | Unhandled OTP exceptions returning HTTP 500 | **Resolved** | `PR #9` (`fb87535`) — mapped to 4xx responses. |
| `BUG-13` | HIGH | Email verification & password reset GET links broken | **Resolved** | `PR #9` (`fb87535`) — added browser GET redirect endpoints (`AuthController.verifyEmailFromBrowser`, `openPasswordResetForm`). |
| `BUG-14` | HIGH | Case-sensitive duplicate email check -> HTTP 500 | **Resolved** | `PR #9` (`fb87535`) — lowercase email check & conflict handling. |
| `BUG-15` | HIGH | Pending instructors issued JWT; Google `accountStatus` null | **Resolved** | `PR #9` (`fb87535`). |
| `BUG-16` | MEDIUM | Auth rate filter skipping `/login` & `/register` / HTML 429 | **Resolved** | `PR #9` (`fb87535`). |
| `BUG-17` | MEDIUM | Stale `UserSecurityIdentityCache` after OTP updates | **Resolved** | `PR #9` (`fb87535`). |
| `BUG-18` | HIGH | Admin settings, integrations & retention had zero runtime effect | **Resolved** | `PR #10` (`cafb10d`) — wired `AdminPlatformConfigService` runtime toggles, SSRF-safe health check, and retention scheduler. |
| `BUG-19` | MEDIUM | Unvalidated `sortBy` causing HTTP 500 | **Resolved** | `PR #10` (`cafb10d`) — `ALLOWED_USER_SORT_FIELDS` / `ALLOWED_COURSE_SORT_FIELDS` whitelists in `AdminService`. |
| `BUG-20` | MEDIUM | Fixed-amount coupon NPE & silent ₹200 cap | **Resolved** | `PR #10` (`cafb10d`) — null-safe `effectivePercentage` check before fixed-amount branch in `CouponService.java:64-67`. |
| `BUG-21` | MEDIUM | Admin unable to download or review individual instructor credentials | **Resolved** | `PR #10` (`cafb10d`) — added `GET .../credentials`, `POST .../review` in `AdminController`, and Download/Verify/Reject actions in `ApprovalsPage.jsx`. |
| `BUG-22` | HIGH | Tax-inclusive vs tax-added mismatch & `Tax (0.18%)` label | **Resolved** | `PR #10` (`cafb10d`) — `CourseManagementPage.jsx:449` displays `Tax included (...% GST)` scaling decimal rates by `100`. |
| `BUG-23` | MEDIUM | Payout bank account regex mismatch (6–18 vs 9–18) | **Resolved** | `PR #10` (`cafb10d`) — `AnalyticsEarningsPage.jsx:320` enforces `/^\d{9,18}$/`. |
| `BUG-24` | MEDIUM | Unauthenticated `/media/**` & synthesized HLS 404 | **Hardened (Legacy Media Frozen)** | `PR #9` / `PR #10` — `SecurityConfig.java:82` enforces `.authenticated()` on `/media/**` and `/api/media/**`. |
| `BUG-25` | HIGH | Free courses forced through ₹499 checkout modal | **Resolved** | `PR #10` (`cafb10d`) — `StudentPortal.jsx:51` short-circuits `amount <= 0 || course.isFree` to `enrollFree`; `RazorpayPaymentModal.jsx:36-42` returns `0` instead of `499`. |
| `BUG-26` | MEDIUM | Completion ignored curriculum lessons when lectures existed | **Resolved** | `PR #10` (`cafb10d`) — `CourseCompletionService.java:387` sums `lectures.size() + lessons.size()`. |
| `BUG-27` | MEDIUM | Fake `4.8` rating, `findAll()` fallback & unused cache | **Resolved** | `PR #10` (`cafb10d`) — wired `CatalogSnapshotProvider` (`publishedCatalog`, `courseSnapshot`) in `CourseCatalogService`. |
| `BUG-28` | MEDIUM | `CourseModal` mock fallback & placeholder metadata | **Resolved** | `PR #30` (`6098852`, `e55ddb8`) — renders real `dbCourse` fields (`category`, `averageRating ?? '—'`, `lectureCount`). |
| `BUG-29` | MEDIUM | Renewal button disabled until past due timestamp | **Resolved** | `PR #10` (`cafb10d`) — `SubscriptionsPanel.jsx:80` enables `"Review renewal"` whenever `s.notice` is issued (`!due` removed). |
| `BUG-30` | MEDIUM | `SignInPage` unwired `rememberMe` & leaked cooldown timer | **Resolved** | `PR #30` (`6098852`, `e55ddb8`). |
| `BUG-31` | MEDIUM | Unverified cached session reload & over-broad 401 wipe | **Resolved** | `PR #30` (`6098852`, `e55ddb8`). |
| `BUG-32` | MEDIUM | Sign-out strands on `#dashboard` & floating payment link | **Resolved** | `PR #30` (`6098852`, `e55ddb8`). |
| `BUG-33` | LOW | Hardcoded `"Focotech"` legacy branding | **Resolved** | `PR #29` (`b7f3a93`, `283e03d`) — rebranded to **MySlate** across 44 files incl. `render.yaml`. |
| `BUG-34` | LOW | Print receipt `window.onload` race (`BillingPage.jsx`) | **Resolved** | `PR #30` (`6098852`, `e55ddb8`). |
| `BUG-35` | CRITICAL | `backend/.dockerignore` exposed `application.properties` | **Resolved** | `PR #9` (`fb87535`) — `backend/.dockerignore:39-40` excludes `application.properties` and `src/main/resources/application.properties`. |
| `BUG-36` | HIGH | `app.ai.service-url` contract conflict (`/synthesize` vs base URL) | **Resolved** | Phase 3 (`3f9bfcc`) + Phase 3.5 `PR #13` (`3deeddf`). |
| `BUG-37` | HIGH | AI service unauthenticated routes, Gemini 3.x names, raw exceptions | **Resolved** | Phase 3 (`3f9bfcc`) + Phase 3.5 `PR #13` (`3deeddf`) / `PR #15` (`cb11d24`). |
| `BUG-38` | MEDIUM | JaCoCo payment coverage script failed on `com/olp/config/**` exclusion | **Resolved** | `PR #35` (`6edbd39`, `33f92eb`) — aligned `backend/scripts/check-payment-coverage.py` with `backend/pom.xml`. |
| `BUG-39` | LOW | 21 empty `catch` blocks swallowing backend exceptions | **Resolved** | `PR #35` (`6edbd39`, `33f92eb`) — cleaned across backend services and `DateTimeParseUtils`. |

### B. Bugs Caught & Fixed During Audit PRs `#48`–`#50`

| ID | Severity | Component | Bug Found | Status & Fix |
| :--- | :--- | :--- | :--- | :--- |
| `BUG-51` | HIGH | `SlateReadingController` | Substring matching marked target words correct when buried inside unrelated words (e.g., `"scared"` matched `"red"`). | **Resolved in `PR #48`** (`d609f4a`, `21ea581`) — replaced substring check with whole-word regex `matchesWholeWord` (`(?<![a-z])...(?![a-z])`); covered by `SlateReadingControllerTest.wholeWordMatchRejectsSubstringsLikeScaredForRed`. |
| `BUG-52` | CRITICAL | `PilotTelemetryController` | SQL queried `child_profiles.active` instead of the actual schema column `child_profiles.is_active`, causing `/api/admin/pilot/summary` to fail at runtime on PostgreSQL. | **Resolved in `PR #49`** (`2fb5388`, `f07755d`) — corrected to `is_active = TRUE` and added `PilotTelemetryPostgresIntegrationTest` running against real PostgreSQL 16 + Flyway `V25` in CI. |
| `BUG-53` | CRITICAL | `SubtopicRepository.findPublishedCoursesWithBandedSubtopics` | JPQL combined `SELECT DISTINCT s.course` with `ORDER BY s.course.id ASC`, which PostgreSQL rejects (`SELECT DISTINCT, ORDER BY expressions must appear in select list`) -> HTTP `500` on K–3 course listing. | **Resolved in `PR #50`** (`e0c0c51`, `74a8026`) — rewrote JPQL to `SELECT c FROM Course c ... AND EXISTS (SELECT 1 FROM Subtopic s WHERE s.course = c AND s.band IS NOT NULL) ORDER BY c.id ASC`; verified in real full-stack Playwright E2E CI. |
