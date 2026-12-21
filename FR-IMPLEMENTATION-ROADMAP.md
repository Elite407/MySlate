# MySlate — Functional Requirements Implementation Roadmap

> [!NOTE]
> **Option B Startup Pivot Notice (2026-12-15):** MySlate has pivoted exclusively to **Option B — K–3 Private AI Tutor (YC "The Privatter" wedge)**. See [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md) and [yc-privatter-k3-tutor-strategy.md](file:///d:/Project/MySlate/Documentation/plans/yc-privatter-k3-tutor-strategy.md). The FR inventory below remains preserved as the enterprise LMS baseline (tag `archive/lms-v1-snapshot`), classified as follows for active development:
> - **Reused / Repurposed (Startup Core):** `A1` Auth (`PARENT` + zero-PII child profiles), `A4`/`A7` Adaptive Quizzes & Mastery Progression (`MasteryService`, `AdaptiveQuizService`), `A10` Streaks/Badges only (no public leaderboards), `A11` AI Tutor & Diagnostic Engine, `A27` Compliance/Settings, `A28` Family Subscription Billing (`PaymentSubscriptionService`).
> - **Internal Curriculum Tooling Only:** `A14`–`A16`, `A24` (internal skill-tree & atomic subtopic authoring).
> - **Frozen / Sunset from Public Startup UI:** `A2`–`A3` MOOC Catalog Storefront, `A5`/`A8` Proctored Exam Hall & Webcam Monitoring, `A9` Course Forums, `A12` University Certificates, `A13`/`A17`/`A18`/`A21`–`A23`/`A25`–`A26` Marketplace Instructor Onboarding, Payouts, Royalties & Coupons.

Working document for auditing the original LMS requirements baseline of MySlate. Every FR from
`Documentation/specifications/functional-requirements.md` is listed with a one-line description, an
inferred status, and a concrete note on what building it involves. Part B adds the
product-completeness items that are not in the FR list but are needed before the platform reads as
a finished product.

**Last surveyed:** 2026-11-17, branch `pranamya`.

---

## 0. Where the codebase stands

| Item | Count |
| :--- | ---: |
| REST endpoints | 361 |
| Controllers | 59 |
| Services | ~90 |
| Entities | ~80 |
| Database tables | 55 |
| Test methods (`@Test` + `@ParameterizedTest`) | 2,498 backend / 87 Python `ai-service` (2026-12-20) |
| Frontend components | 29 |
| Frontend API wrapper (`src/services/api.js`) | 248 lines |

**The headline finding: the backend is far ahead of the frontend.** 361 endpoints are exposed and
only a fraction are reachable from the UI. `react-router-dom` is installed but never imported, so
there is **not a single route** — the whole app is one page switching on `useState`. Most of the FRs marked Done below are done
*in the backend only*. This gap is the single biggest thing standing between the current repo and
something that looks like a complete product.

### Status legend

| Mark | Meaning |
| :--- | :--- |
| **Done** | Backend endpoint + persistence exist, usually tagged with the FR id in source |
| **Partial** | Some of it exists — typically backend without UI, or one role's half of a two-role flow |
| **To do** | No implementation found |
| **UI only** | Backend has nothing to do; this is purely a frontend behaviour |

Status was inferred from controllers, entities, schema and FR tags in source comments. It reflects
*existence*, not verified correctness — treat it as a map, not a test report.

---

# Part A — Functional Requirements

## A1. Student — Account and Profile (FR-S01 to FR-S03)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S01 | Register and create an account | Done | `AuthController POST /register` + OTP verify flow |
| FR-S02 | Log in, log out, reset password | Done | JWT login, `TokenBlacklistService` logout, OTP password reset |
| FR-S03 | View and update profile | Done | `StudentProfileController GET/PUT /profile` |

## A2. Student — Course Discovery and Enrollment (FR-S05 to FR-S10)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S05 | Browse and search courses | Done | `GET /api/courses` with `search`; cached via `CatalogSnapshotProvider` |
| FR-S06 | Filter by domain, duration, rating, subject | **Partial** | `category` column exists; no duration or rating filter, and no filter params on the public endpoint. Add `category`/`level`/`minRating` query params, a `duration_minutes` rollup on course, and indexes. Note `k6-load-test.js` already sends `category=` which the API silently ignores |
| FR-S07 | Detailed course info incl. syllabus, prerequisites, outcomes | Done | `GET /api/courses/{id}`, `course_prerequisites`, `course_modules` |
| FR-S08 | Enroll in available courses | Done | `POST /api/courses/{id}/enroll`, gated on payment where priced |
| FR-S09 | View enrolled courses | Done | `GET /api/students/my-courses` |
| FR-S10 | Bookmark courses; download earned certificate | Done | `BookmarkController`, `CertificateController` |

## A3. Student — Learning and Course Content (FR-S11 to FR-S18a)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S11 | Access learning content of enrolled courses | Done | `StudentLearningController`, access-gated lecture masking |
| FR-S12 | Watch, pause, resume, seek video | **UI only** | Build the player page; backend already serves URLs and positions |
| FR-S13 | Remember and resume playback position | Done | `POST/GET /lectures/{id}/playback-position` |
| FR-S14 | Access and download permitted materials | Done | `lecture_materials`, `/materials/{id}/download`, view-only flag honoured |
| FR-S15 | Mark content as completed | Done | `CourseProgressController` |
| FR-S16 | Track and display progress per course | Done | `GET /api/courses/{id}/progress`, `lesson_progress` |
| FR-S17 | Bookmark lectures and resources | Done | `lecture_bookmarks`, `POST /lectures/{id}/bookmark` |
| FR-S18a | Search topics/keywords inside video lectures | Done | `/courses/{id}/lectures/search` backed by `CaptionParser`. **Strong demo feature with no UI yet** — build the transcript search panel with timestamp jump |

## A4. Student — Quizzes (FR-S18b to FR-S26)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S18b | View and attempt quizzes | Done | `StudentQuizController` |
| FR-S19 | Show instructions, duration, question count, max marks | Done | `GET /{quizId}/settings` |
| FR-S20 | MCQ, multi-select, true/false, numerical, descriptive | Done | `QuestionType` enum, `AutoGradingService` + manual path |
| FR-S21 | Save response on "save and next" | Done | `POST /{quizId}/attempts/{id}/answers` |
| FR-S22 | Display remaining time | **Partial** | Attempt start/expiry stored server-side; needs a countdown UI that trusts the server clock, not the browser |
| FR-S23 | Navigate between questions and submit | Done | `/questions`, `/submit` |
| FR-S24 | Auto-submit when time expires | Done | Expiry enforced in `QuizAttemptService` |
| FR-S25 | View marks and results after submission | Done | `GET /attempts/{id}/evaluation`, gated by publish settings |
| FR-S26 | Review answers and feedback when enabled | Done | Review-visibility toggle honoured |

## A5. Student — Examinations (FR-S33 to FR-S40)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S33 | View upcoming, ongoing, completed exams | Done | `GET /courses/{id}/exams` |
| FR-S34 | Show instructions, schedule, duration, marks, eligibility | Done | `GET /exams/{id}`, `/eligibility` |
| FR-S35 | Start exam during permitted window | Done | `POST /exams/{id}/start` |
| FR-S36 | Auto-save responses during attempt | Done | `ExamAttempt` answer persistence |
| FR-S37 | Show remaining time and auto-submit | **Partial** | Server-side expiry done; countdown UI missing |
| FR-S38 | Manual submit | Done | Exam submit endpoint |
| FR-S39 | View results after evaluation and publication | Done | `AssessmentPublishController` gates visibility |
| FR-S40 | Question-wise marks and feedback when permitted | Done | Evaluation response includes per-question breakdown |

## A6. Student — Question Reporting (FR-S41 to FR-S45)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S41 | Report problematic questions | Done | `POST /api/student/assessments/.../report` |
| FR-S42 | Select reason and give explanation | Done | `StudentQuestionReport` fields |
| FR-S43 | View status of submitted reports | **Partial** | Stored, but no student-facing "my reports" endpoint. Add `GET /api/student/question-reports` |
| FR-S44 | Notify student of resolution | **Partial** | `NotificationService` exists; wire an event on report resolution |
| FR-S45 | Apply approved corrections to affected results | Done | `QuestionCorrectionService`, `GradingResultVersioningService` |

## A7. Student — Marks and Performance (FR-S46 to FR-S52a)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S46 | View marks across quizzes, assignments, exams | **Partial** | Per-assessment results exist; no unified gradebook. Add `GET /api/student/grades` aggregating all three |
| FR-S47 | Overall performance and completion percentage | **Partial** | Course progress exists; no cross-course summary |
| FR-S48 | Maintain assessment result history | Done | `result_versions`, `ResultHistoryService` |
| FR-S49 | Topic-wise performance | **To do** | Needs a `topic`/`tag` column on `questions`, then aggregate attempt answers by topic |
| FR-S50 | Identify topics needing practice | **To do** | Builds on FR-S49: flag topics below a threshold; simple rule-based is enough |
| FR-S51 | Track performance over time | **To do** | Time-series endpoint over attempt history; charting on the frontend |
| FR-S52a | Personalized study schedule | **To do** | Larger feature: deadlines + progress + a scheduling rule set. Consider deferring |

## A8. Student — Exam Monitoring and Anti-Cheating (FR-S52b to FR-S61)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S52b | Activity log per monitored attempt | Done | `exam_monitoring_events` |
| FR-S53 | Detect tab/window focus loss | **Partial** | Ingest endpoint exists (`POST /student/exam-attempts/{id}/monitoring-events`); the browser-side listeners that emit events are missing |
| FR-S54 | Record timestamp and duration of each event | Done | `MonitoringEventType`, severity, timing fields |
| FR-S55 | Notify students when monitoring rules trigger | **Partial** | Needs in-attempt warning UI |
| FR-S56 | Randomized question and option ordering | Done | `ExamRandomizationService` |
| FR-S57 | Generate different exam sets from a bank | Done | `ExamBlueprint`, `GET /exams/{id}/sets` |
| FR-S58 | Fullscreen exam mode | **To do** | Frontend Fullscreen API + exit detection feeding the monitoring endpoint |
| FR-S59 | Request explicit screen-share permission | **Partial** | `POST /exams/{id}/consent` exists; `getDisplayMedia` flow missing |
| FR-S60 | Record screen-share start/stop/termination | **Partial** | Event types exist; emitters missing |
| FR-S61 | Associate monitoring events with the attempt | Done | FK on `exam_attempts` |

## A9. Student — Communication (FR-S62 to FR-S65)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S62 | View course announcements | Done | `GET /courses/{id}/announcements` |
| FR-S63 | Ask questions about course content | **To do** | No discussion feature exists. New `course_questions` table, post/list endpoints, per-lecture threading |
| FR-S64 | Participate in discussions, see instructor replies | **To do** | Threaded replies on FR-S63, with instructor-answer marking |
| FR-S65 | Notify about events, deadlines, new content, exams | **Partial** | `NotificationController` only has list + unread-count. Add mark-read, preferences, and emit events from course/exam/content changes |

## A10. Student — Gamification (FR-S66 to FR-S70)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S66 | Award points for learning activities | **To do** | `points_ledger` table + award rules on lecture-complete / quiz-pass events |
| FR-S67 | Track learning streaks | **To do** | Daily-activity rollup. Note `DailyStreakCalendar.jsx` already exists on the frontend with **no backend behind it** |
| FR-S68 | Award badges for achievements | **To do** | `badges` + `user_badges`, rule evaluation on the same events |
| FR-S69 | View achievements, badges, points | **To do** | Profile section; depends on the three above |
| FR-S70 | Optional leaderboards and challenges | **To do** | Ranked query with opt-in privacy flag |

## A11. Student — AI Assistance (FR-S71 to FR-S76)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S71 | AI assistant for course queries | **To do** | No AI integration exists anywhere in the codebase |
| FR-S72 | Ask questions about permitted content | **To do** | Retrieval over transcripts (`CaptionParser` output) + materials, scoped to enrolled courses. Enforce the same access rules as lecture masking |
| FR-S73 | Summarize videos and materials | **To do** | Summarize transcript per lecture; cache the result |
| FR-S74 | Explain assessment questions where enabled | **To do** | Gate behind the instructor's review-visibility setting |
| FR-S75 | Identify weak topics | **To do** | Pairs with FR-S49/S50 |
| FR-S76 | Recommend resources and practice questions | **To do** | Rule-based first; `RecommendedCourses.jsx` currently uses static data |

## A12. Student — Completion and Certificates (FR-S77 to FR-S79)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-S77 | Determine completion criteria satisfied | Done | `CourseCompletionService`, `course_completion_criteria` |
| FR-S78 | View and obtain certificate | Done | `POST /courses/{id}/claim-certificate`, public `/verify/{code}` |
| FR-S79 | Maintain record of earned certificates | Done | `certificates` table |

---

## A13. Instructor — Account and Profile (FR-I01 to FR-I04)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I01 | Register subject to admin approval | Done | Approval state machine on `User` |
| FR-I02 | Log in, log out, reset password | Done | Shared auth |
| FR-I03 | Profile with qualifications, expertise, bio | Done | `InstructorProfileController` |
| FR-I04 | Upload profile picture and credentials | Done | `instructor_credentials`, picture upload/delete |

## A14. Instructor — Course Creation (FR-I05 to FR-I12, FR-I58 to FR-I60)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I05 | Create course with title, description, category, prerequisites, outcomes | Done | `InstructorCourseController POST` |
| FR-I06 | Organize into modules, sections, lessons | Done | `CourseStructureController` (full CRUD + reorder) |
| FR-I07 | Save as draft | Done | `CourseStatus.DRAFT`, `/draft` |
| FR-I08 | Submit for admin review | Done | `CourseSubmission`, `/submit`, `/resubmit` |
| FR-I09 | Edit, update, unpublish | Done | `/{id}`, `/{id}/status` |
| FR-I10 | Pricing, discounts, enrollment limits | Done | `CoursePricingService`, `CouponController` |
| FR-I11 | Define prerequisites | Done | `course_prerequisites` |
| FR-I12 | Archive or delete | Done | Status transitions + delete |
| FR-I58 | Request association with any course | Done | `CourseAssociationController` |
| FR-I59 | Multiple instructors per course | Done | `course_instructors`, `CourseInstructorRole` |
| FR-I60 | List associated courses | Done | Paged associated-courses queries |

## A15. Instructor — Content Upload (FR-I13 to FR-I18, FR-I61, FR-I62)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I13 | Upload video lectures | Done | `VideoUploadController` with resumable upload |
| FR-I14 | Upload notes, PDFs, presentations | Done | `SupplementaryMaterialController`, virus scan hook |
| FR-I15 | Notify of transcoding status | Done | `VideoTranscoderWebhookController`, `VideoUploadStatus` |
| FR-I16 | Reorder, replace, remove content | Done | Reorder endpoints across modules/sections/lessons/lectures |
| FR-I17 | Mark materials downloadable or view-only | Done | Flag honoured in `/download` vs `/viewer` |
| FR-I18 | Schedule content release date/time | Done | `ScheduledContentReleaseService`, `ContentReleaseController` |
| FR-I61 | Upload only to associated courses | Done | Association check in `InstructorMediaService` |
| FR-I62 | Students stream uploaded video | **Partial** | Backend serves it; player UI missing (same gap as FR-S12) |

## A16. Instructor — Quizzes and Assessments (FR-I19 to FR-I24)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I19 | Create quizzes tied to courses/modules | Done | `QuizController` |
| FR-I20 | Configure duration, count, marks, attempts | Done | `/quizzes/{id}/settings` |
| FR-I21 | Add all supported question types | Done | `QuestionController` |
| FR-I22 | Define correct answers and marking schemes | Done | Marking scheme on `Question` |
| FR-I23 | Toggle answer review and feedback | Done | `/quizzes/{id}/review-toggle` |
| FR-I24 | Maintain a reusable question bank | Done | `/questions/bank`, copy + versions |

## A17. Instructor — Examinations (FR-I25 to FR-I29)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I25 | Create and schedule exams with eligibility | Done | `ExamController` |
| FR-I26 | Configure monitoring rules | Done | `ExamMonitoringConfig` |
| FR-I27 | Generate randomized exam sets | Done | `ExamBlueprint` + randomization service |
| FR-I28 | Publish results after evaluation | Done | `AssessmentPublishController` |
| FR-I29 | Review monitoring logs and flagged activity | Done | `ExamMonitoringLogController`, `ExamAttemptReviewController` |

## A18. Instructor — Grading (FR-I30 to FR-I34)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I30 | Grade descriptive submissions | Done | `InstructorGradingController`, `DescriptiveGradingService` |
| FR-I31 | Provide feedback and comments | Done | Feedback on graded submissions |
| FR-I32 | Override auto-grades with justification | Done | `/override` with recorded reason |
| FR-I33 | Notify of pending ungraded submissions | Done | `PendingGradingAlertController`, daily digest |
| FR-I34 | Publish or withhold results | Done | Publish/withhold endpoints |

## A19. Instructor — Question Reports (FR-I35 to FR-I38)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I35 | Notify instructor of a reported question | Done | `ReportedQuestionAlertController` inbox |
| FR-I36 | Review and correct, invalidate, or dismiss | Done | `ReportedQuestionReviewController` |
| FR-I37 | Apply corrections to affected results | Done | `/apply-correction` + result re-versioning |
| FR-I38 | Notify students of resolution status | **Partial** | Mirror of FR-S44 — emit the notification on resolution |

## A20. Instructor — Communication (FR-I39 to FR-I42)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I39 | Post announcements | Done | `InstructorAnnouncementController` |
| FR-I40 | Respond to questions, join discussions | **To do** | Depends on FR-S63/S64 |
| FR-I41 | Send notifications on deadlines and new content | **Partial** | Service exists; triggers not wired for all events |
| FR-I42 | Moderate discussion posts in own courses | **To do** | Depends on FR-S63/S64 |

## A21. Instructor — Analytics (FR-I43 to FR-I47)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I43 | Enrollment statistics | **Partial** | `countEnrollmentsByCourseIds` exists; no analytics endpoint or dashboard |
| FR-I44 | Aggregate and individual performance | **To do** | Aggregate over attempts per course/cohort |
| FR-I45 | Completion rates and engagement metrics | **To do** | Progress rollups, per-lecture drop-off |
| FR-I46 | Commonly missed topics or questions | **To do** | Needs question topics (FR-S49) |
| FR-I47 | Export performance reports | **To do** | CSV/XLSX streaming export |

> **Watch the query shape here.** An analytics dashboard is exactly the code that reintroduces the
> N+1 pattern fixed in the catalog. Write these as grouped aggregate queries from the start, and
> re-run `benchmarks/benchmark-runner.py` afterwards.

## A22. Instructor — Earnings, Gamification, AI, Certification (FR-I48 to FR-I57)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-I48 | Earnings summary | Done | `InstructorPayoutController /earnings` |
| FR-I49 | Payout history and status | Done | `/payouts/history`, halt/unhalt |
| FR-I50 | Configure payout account | Done | `BankAccountController` |
| FR-I51 | Configure points, badges, streaks per course | **To do** | Depends on FR-S66 to S68 |
| FR-I52 | Enable/disable leaderboards and challenges | **To do** | Depends on FR-S70 |
| FR-I53 | AI-suggested quiz questions from content | **To do** | Generate from transcripts; must land in draft state |
| FR-I54 | AI summaries of performance trends | **To do** | Depends on FR-I44 analytics |
| FR-I55 | Review and edit AI content before publishing | **To do** | Mandatory human-approval step for FR-I53/I54 — build it with them, not after |
| FR-I56 | Define certificate completion criteria | Done | `course_completion_criteria` |
| FR-I57 | View certificates issued | Done | `InstructorCertificateController` |

> **Note on FR numbering.** Source comments reference `FR-I64` to `FR-I74`, which do not exist in
> `functional-requirements.md` (it ends at FR-I62). Either the spec is out of date or those tags are
> wrong. Worth reconciling before anyone audits traceability.

---

## A23. Admin — Access Management (FR-A01 to FR-A05)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-A01 | Admin login with elevated privileges | Done | Role-based security config |
| FR-A02 | Create, update, suspend, delete accounts | Done | `AdminController` user endpoints |
| FR-A03 | Verify and approve instructor registrations | Done | `/instructors/{id}/approve|reject` |
| FR-A04 | Assign or revoke admin/sub-admin roles | **To do** | Role is a single string today. Needs a permissions model (roles + grants) and checks across admin endpoints — touches security config broadly |
| FR-A05 | Reset passwords on behalf of users | **To do** | Admin-triggered reset that reuses the OTP flow; must be written to the audit log |

## A24. Admin — Course Approval (FR-A06 to FR-A10)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-A06 | Review submitted courses | Done | `/courses/pending` |
| FR-A07 | Approve, reject, request changes with reasons | Done | All three endpoints exist |
| FR-A08 | Unpublish, archive, remove a live course | Done | `/unpublish`, delete |
| FR-A09 | List all courses filterable by status | Done | `GET /api/admin/courses` |
| FR-A10 | Assign or reassign instructors | Done | Association approve/reject + `/courses/{id}/instructors` |

## A25. Admin — Moderation and Oversight (FR-A11 to FR-A19)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-A11 | Review flagged content, posts, comments | **Partial** | `ContentDeclarationController` covers copyright takedowns only. Discussion moderation blocked on FR-S63 |
| FR-A12 | Remove or edit violating content | **Partial** | `/remove`, `/replace` exist for declared content; no general path |
| FR-A13 | Moderation queue ordered by severity/age | **To do** | Unified queue across content declarations, reported questions and (later) posts |
| FR-A14 | Notify the user when moderation acts on their content | **Partial** | Wire notifications into the takedown flow |
| FR-A15 | View escalated unresolved question reports | Done | `/escalate-unresolved` |
| FR-A16 | Override or finalize a disputed report | **Partial** | Instructor review exists; add an admin override that re-versions results |
| FR-A17 | Platform-wide exam schedules and monitoring logs | **To do** | Admin-scoped versions of the instructor monitoring endpoints |
| FR-A18 | Review flagged monitoring incidents across courses | **To do** | Cross-course flagged-attempt query |
| FR-A19 | Invalidate an attempt on confirmed malpractice | Done | Tagged in exam attempt review |

## A26. Admin — Analytics and Finance (FR-A20 to FR-A26)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-A20 | Platform-wide stats: users, courses, enrollments, revenue | **To do** | One aggregate endpoint + dashboard. High visual payoff for a demo, low effort |
| FR-A21 | Generate and export usage/growth reports | **To do** | Date-ranged aggregates + CSV export |
| FR-A22 | Instructor performance metrics across courses | **To do** | Builds on FR-I43 to I45 |
| FR-A23 | View all transactions, refunds, payouts | Done | `/payments/admin/all`, `/admin/transactions` |
| FR-A24 | Approve/reject out-of-policy refunds | Done | `ExceptionalRefundController` queue + decision |
| FR-A25 | Configure pricing rules, commission, discounts | Done | `PaymentPolicyController`, `FinancialGovernanceController` |
| FR-A26 | Initiate or halt instructor payouts | Done | `/payouts/{id}/settle|halt|unhalt` |

## A27. Admin — Communication and Configuration (FR-A27 to FR-A32)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-A27 | Broadcast announcements to all or segments | **To do** | Segment query (role, course, status) + fan-out through `NotificationService`. Batch the writes |
| FR-A28 | Configure notification templates | **To do** | `notification_templates` table with placeholder substitution; `EmailService` already does the sending |
| FR-A29 | Configure certificate templates, gamification, AI availability | **To do** | A `platform_settings` key-value store with typed accessors |
| FR-A30 | Data-retention and privacy settings | **To do** | Retention jobs plus account export/delete. Pairs with a privacy policy page |
| FR-A31 | Audit log of all admin actions | **Partial** | `course_audits` and payment audit exist; no platform-wide log. Add an `admin_audit` table written from a `@ControllerAdvice` or AOP aspect so new endpoints are covered automatically |
| FR-A32 | Manage third-party integrations | **To do** | Settings UI over FR-A29 for gateway, CDN and AI keys |

---

## A28. Payment Gateway (FR-PG01 to FR-PG15)

| FR | Requirement | Status | What implementing it involves |
| :--- | :--- | :--- | :--- |
| FR-PG01 | Process payments in supported currencies | Done | `PaymentService`, `CurrencyController`, Razorpay + Stripe clients |
| FR-PG02 | Cards, UPI, net banking, wallets | Done | `SimulatedPaymentMethods`, `UpiQrController` |
| FR-PG03 | Real-time transaction status | Done | `/status/{orderId}` |
| FR-PG04 | Enroll only after confirmed success | Done | Enforced in `PaymentEventActions` |
| FR-PG05 | Full and partial refunds | Done | `RefundController`, `RefundPolicy` |
| FR-PG06 | Refund status via callback/webhook | Done | `PaymentWebhookService` |
| FR-PG07 | Instructor payout disbursement | Done | `PaymentSettlementService` |
| FR-PG08 | Payout status updates | Done | Earning status transitions |
| FR-PG09 | PCI-DSS compliant handling, no raw card data | **Partial** | Hosted checkout keeps card data out of the app — correct by design. Needs documenting rather than coding; confirm no PAN is ever logged |
| FR-PG10 | Tokenization for repeat/subscription billing | **Partial** | `PaymentSubscriptionController` exists; token vaulting is simulated |
| FR-PG11 | Fraud-detection signals | Done | `FraudDetectionService` |
| FR-PG12 | Transaction logs for reconciliation | Done | `ReconciliationController /report` |
| FR-PG13 | Chargeback and dispute notification | **Partial** | `PaymentEvidenceController` handles evidence; no inbound chargeback webhook branch |
| FR-PG14 | Webhooks for key events | Done | `PaymentWebhookController` |
| FR-PG15 | Verify webhook authenticity via signature | Done | `PaymentWebhookSignature`, `PaymentWebhookAuthenticator` |

---

# Part B — Product completeness (beyond the FR list)

These are not in the specification but are what separate "a lot of endpoints" from "a product".

## B1. Close the frontend gap — **the top priority**

361 endpoints, 29 components, and no router. Nothing else on this list matters as much.

| Item | What it involves |
| :--- | :--- |
| **Add React Router** | `react-router-dom` v7 is in `package.json` but **never imported** — zero `<Route>` elements in the app. Real URLs, deep links, 404 page, auth guards per role |
| **Video player page** | Unblocks FR-S12, FR-I62; add FR-S13 resume and FR-S18a transcript search to it |
| **Quiz and exam runner** | Timer, navigation, save-and-next, auto-submit, monitoring hooks (FR-S22, S37, S53, S58) |
| **Course builder UI** | `CourseStructureController` has 20 endpoints and no interface |
| **Expand `api.js`** | 248 lines against 361 endpoints; split per domain rather than one file |
| **Catalog filters** | FR-S06; also makes the catalog look finished |
| **Loading, empty and error states** | Currently inconsistent; biggest cheap win for perceived quality |
| **Responsive and accessible** | `useModalAccessibility.js` and `paymentA11y.js` show it's started — finish it |

## B2. Ship it

| Item | What it involves |
| :--- | :--- |
| **Live deployment** | `docker-compose.yml`, both Dockerfiles and `cd.yml` (GHCR) exist but no live URL. Mostly done — finish it |
| **Seed a demo dataset** | Realistic courses, lectures, quizzes, and a read-only demo login for each role |
| **README with screenshots** | First thing anyone sees |

## B3. Operational maturity

| Item | What it involves |
| :--- | :--- |
| **OpenAPI / Swagger UI** | Not in `pom.xml`. One dependency documents all 361 endpoints |
| **Rate limiting** | None. OTP and login endpoints send real email and are abusable as written. Bucket4j per IP |
| **Refresh tokens** | Single 24h JWT today; `TokenBlacklistService` exists for logout. Add short access + rotating refresh |
| **Actuator + metrics** | Health, readiness, HTTP latency, and cache hit rate — turns the benchmark story into a live one |
| **Structured logging + request ids** | Correlate a request across services when debugging |
| **Error-response consistency** | Audit `GlobalExceptionHandler` covers every new controller |

## B4. Performance guardrails

The catalog N+1 fix (p95 7.7 s → 118 ms) is easy to undo as features land.

| Item | What it involves |
| :--- | :--- |
| **Paginate the public catalog** | `GET /api/courses` still returns an unbounded list and filters in Java |
| **Re-run benchmarks per milestone** | `benchmarks/benchmark-runner.py` + the k6 script, saved under `benchmarks/results/` |
| **Fix the k6 p99** | 495 ms vs a 300 ms threshold, caused by 30 s cache expiry. Refresh-ahead or jittered TTL |
| **Index review** | `db/02-indexes.sql` predates most of the 55 tables |
| **N+1 regression test** | Assert query counts on hot endpoints so a dashboard can't silently reintroduce the problem |

## B5. Scope guidance

**Do first (highest value per hour):** router + video player + quiz runner (B1), live deployment (B2),
Swagger and rate limiting (B3), catalog filters and pagination (FR-S06, B4).

**Do next:** notifications wired end to end (FR-S65, A27, A28), admin platform stats (FR-A20),
instructor analytics (FR-I43 to I45), discussion forum (FR-S63, S64, I40, I42).

**Defer:** AI assistance (FR-S71 to S76, I53 to I55) — largest effort, needs a provider decision, and
no part of it exists yet. Gamification (FR-S66 to S70) is cheaper and demos better.
FR-A04 sub-admin permissions touches every admin endpoint; do it when the admin surface settles.

**Already strong — don't rebuild:** payments (FR-PG01 to PG15 essentially complete), assessments,
exam monitoring, course structure, certificates.

---

## Appendix — Known inconsistencies to reconcile

1. **FR-I64 to FR-I74** are tagged in source but absent from the spec (which ends at FR-I62).
2. **Duplicate FR ids in the spec:** FR-S18 and FR-S52 are each used twice. Listed above as `a`/`b`.
3. **Legacy `MYSLATE_TODO.md` removed:** Prior Nov 2026 audit items are superseded by [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md) and preserved on `archive/lms-v1-snapshot`; `CacheConfig` and `CatalogSnapshotProvider` are implemented with runs in `benchmarks/results/`.
4. **Test count reconciled (2026-12-20):** **2,498** backend Surefire tests and **87** Python `ai-service` unit/parity tests (superseding prior 541 / 549 / 566 / 1,579 counts).
5. **`k6-load-test.js` sends `category=`** which the API ignores (FR-S06).
