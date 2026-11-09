# Backend Test Coverage Report

**Project:** Online Learning Platform (Spring Boot 3.3.4, Java, Neon PostgreSQL)
**Date measured:** 2026-11-08
**Tooling:** JUnit 5, Mockito, Spring Test (MockMvc), JaCoCo 0.8.12
**Command:** `cd backend && mvn clean test jacoco:report -B`

---

## 1. Summary

| Metric | Before | After |
|---|---|---|
| Instruction coverage | 13% (784 of 5,946) | **94% (5,664 of 6,013)** |
| Branch coverage | 7% (43 of 578) | **90% (527 of 584)** |
| Line coverage | 14% (176 of 1,304) | **96% (1,267 of 1,324)** |
| Method coverage | 18% (44 of 243) | **95% (233 of 245)** |
| Test classes | 3 | **33** |
| Test cases | 37 | **541** |
| Failures / errors / skipped | 0 / 0 / 0 | **0 / 0 / 0** |

The "before" figures come from the first JaCoCo run (screenshot 1). Only `AdminService`, `CourseCatalogService` and `YoutubeUtil` had any coverage. Every instructor, student, auth, OTP, JWT and email class sat at 0%.

The total instruction count rose slightly (5,946 to 6,013) because a security fix landed on `main` between the two runs (`JwtAuthenticationFilter` now revokes suspended accounts).

---

## 2. Screenshots

### 2.1 Before: baseline (13% instruction / 7% branch)

![JaCoCo baseline, overall](images/jacoco-coverage/01-before-overall.png)

### 2.2 After: overall (94% instruction / 90% branch)

![JaCoCo after, overall](images/jacoco-coverage/02-after-overall.png)

### 2.3 After: `com.olp.service` (97% instruction / 90% branch)

![JaCoCo after, service package](images/jacoco-coverage/03-after-service-package.png)

### 2.4 After: `com.olp.controller` (100% instruction / 90% branch)

![JaCoCo after, controller package](images/jacoco-coverage/04-after-controller-package.png)

---

## 3. Results by package

| Package | Instruction | Branch | Notes |
|---|---|---|---|
| `com.olp.controller` | 100% | 90% | All 13 controllers fully executed |
| `com.olp.service` | 97% | 90% | 14 services; 11 at 100% instruction |
| `com.olp.util` | 100% | 100% | `YoutubeUtil` |
| `com.olp.exception` | 99% | 50% | `GlobalExceptionHandler` |
| `com.olp.security` | 56% | 100% | `JwtUtil` and `JwtAuthenticationFilter` fully covered; `SecurityConfig` is 0% (see section 6) |
| `com.olp.repository` | 0% | n/a | Only `EnrollmentCheckRepository` (a JDBC class) |
| `com.olp` | 0% | n/a | Application entry point |

### Service layer, per class

| Class | Instruction | Branch |
|---|---|---|
| `CourseCatalogService` | 100% | 97% |
| `AuthService` | 100% | 100% |
| `InstructorCourseService` | 100% | 100% |
| `InstructorProfileService` | 100% | 97% |
| `InstructorLectureService` | 99% | 97% |
| `StudentProfileService` | 100% | 100% |
| `CourseProgressService` | 100% | 100% |
| `ReviewService` | 100% | 100% |
| `BookmarkService` | 100% | 100% |
| `MyCoursesService` | 100% | 100% |
| `UserService` | 100% | 100% |
| `EmailService` | 100% | 100% |
| `OtpAuthService` | 92% | 72% |
| `AdminService` | 93% | 57% |

---

## 4. What the 541 tests cover

All tests are unit tests with mocked dependencies. None need a database, mail server or network.

| Area | Test classes | What is verified |
|---|---|---|
| Instructor side | `InstructorCourseServiceTest`, `InstructorLectureServiceTest`, `InstructorProfileServiceTest` and their 3 controller tests | Ownership checks, validation order, lecture reorder and renumbering rules, YouTube URL handling, status normalisation, profile identity guards |
| Student side | `StudentProfileServiceTest`, `MyCoursesServiceTest`, `CourseProgressServiceTest`, `BookmarkServiceTest`, `ReviewServiceTest`, `CourseCatalogServiceExtraTest` and their controller tests | Role guards, enrollment checks, idempotent bookmark and progress writes, progress percentage rounding, review rules |
| Auth and OTP | `AuthServiceTest`, `OtpAuthServiceTest`, `UserServiceTest`, `EmailServiceTest` | Registration, login, account-status rules, OTP expiry, 3-attempt lockout, password reset, mail failure mapping |
| Security | `JwtUtilTest`, `JwtAuthenticationFilterTest`, `JwtAuthenticationFilterBranchTest` | Token round trip, expired / tampered / wrong-secret tokens, Bearer parsing, suspended / pending / rejected accounts blocked with 403 |
| HTTP contract | `ApiErrorHandlingMockMvcTest` | Validation errors to 400, duplicate email 409, bad credentials 401, account status 403, not found 404, malformed JSON 400 |
| Utility | `YoutubeUtilTest` | Every supported URL format plus invalid inputs |
| Pre-existing | `AdminServiceTest`, `AdminControllerTest`, `CourseCatalogServiceTest` | Unchanged |

---

## 5. How the number was measured

- JaCoCo is bound to the Maven `test` phase in `backend/pom.xml`, so one command runs the tests and writes the report.
- The report is at `backend/target/site/jacoco/index.html`. Per-class data is in `jacoco.csv` and `jacoco.xml` next to it.
- **Exclusions:** DTOs (`com/olp/dto/**`), entities (`com/olp/entity/**`) and config (`com/olp/config/**`) are excluded, so the percentages describe business logic, not getters and setters. State this if asked.
- Surefire reported 541 tests, 0 failures, 0 errors, 0 skipped.

To reproduce:

```powershell
cd "D:\Project\Online Learning Platform\backend"
mvn clean test jacoco:report -B
Start-Process target\site\jacoco\index.html
```

---

## 6. Known gaps (be upfront about these)

1. **`SecurityConfig` is 0% covered.** It holds the route and role rules. Testing it properly needs a Spring context (`@WebMvcTest` or `@SpringBootTest`). `@PreAuthorize` rules are not exercised either, because the MockMvc suite uses standalone setup, which bypasses security.
2. **`EnrollmentCheckRepository` is 0% covered.** It runs raw JDBC, so a real test needs a database (for example Testcontainers). Services that call it are tested with it mocked.
3. **Unit tests, not integration tests.** Repositories, JPA queries, schema validation and the full request path against PostgreSQL are not covered by this suite.
4. **Remaining branch gaps:** `OtpAuthService` (72% branch) and `AdminService` (57% branch).
5. **Stale JaCoCo exclude:** `pom.xml` excludes `com/olp/BackendApplication.class`, but the entry point is `com.olp.OnlineLearningApplication`, so it still shows as 0%. Harmless, but the exclude could be corrected.

---

## 7. Issues the tests exposed (not fixed)

Writing branch-level tests surfaced current behaviour worth a follow-up:

1. `OtpInvalidException`, `OtpExpiredException` and `TooManyOtpAttemptsException` have no handler in `GlobalExceptionHandler`, so a wrong or expired OTP returns HTTP 500 instead of a 4xx.
2. `application.properties.example` documents `jwt.secret` / `jwt.expiration`, but `JwtUtil` reads `app.jwt.secret` / `app.jwt.expiration-ms`.
3. `CourseCatalogService.enrollCourse` does not check that the course is published.
4. `ReviewService.addReview` does not validate the 1 to 5 rating range in the service layer.
5. `InstructorCourseService.updateCourseStatus` lets an instructor set any status, including `PUBLISHED` and `REJECTED`, with no transition rules.

---

## 8. Resume bullet

> Raised backend test coverage from 13% to 94% instruction and 90% branch (JaCoCo) by writing 540+ JUnit 5 / Mockito / MockMvc tests across the service, controller and JWT-security layers of a Spring Boot platform, covering OTP two-factor flows, role-based access and account-status revocation, with 0 failures.

Interview notes:
- **"What is excluded?"** DTOs, entities and config, so the figure reflects logic. `SecurityConfig` and the JDBC repository are not covered.
- **"Is that integration coverage?"** No. These are isolated unit tests with mocked repositories; the MockMvc suite verifies HTTP error mapping, not the database.
- **"What did the tests find?"** Section 7. The OTP-returns-500 gap is the strongest example.
