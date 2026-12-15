# Final GUI Testing Report — Focotech (Online Learning Platform)

**Application Under Test (Frontend):** `https://online-learning-platform-xi-two.vercel.app/` (Production bundle `index-CzfrJL8z.js`, `index-Dobt2NX3.css`)  
**Backend API:** `https://online-learning-platform-7iql.onrender.com/api`  
**Repository Baseline:** `main` (`6bfff9a`, post-PR #372 – #378)  
**Test Date:** 2026-12-03  
**Viewports Tested:** Desktop (`1440×900`) and Mobile (`375×812`)  
**Browser Engine:** Google Chrome (Chrome DevTools automated GUI verification)

---

## 1. Executive Summary

End-to-end GUI testing was executed across all user-facing modules of **Focotech (Online Learning Platform)** covering **Public / Landing**, **Student**, **Instructor**, and **Admin** portals on both desktop (`1440×900`) and mobile (`375×812`) viewports.

### Verified Highlights & Regression Fixes
1. **Public & Auth Experience:** Catalog loading (`GET /api/courses` → `200`), live search & reset, `Apply to teach` (`#signup-teach` role preselection), mobile drawer navigation (including `Sign in`), password visibility toggle, `Forgot password?` flow, and Google Sign-In (`0` `[GSI_LOGGER]` errors or warnings) all passed.
2. **Certificate Verification & PDF Download:**
   * Public landing verifier (`"Is it real? Check in one line."`) accurately validates issued codes (`OLP-5-4-A881C063` → `200`) and rejects invalid codes (`OLP-TEST-0000` → `404`).
   * Direct QR verification route (`/certificates/verify?code=OLP-5-4-A881C063`) serves the app (`200`), prefills the code, and auto-verifies.
   * Student earned certificates include **`Download PDF`** (`GET /api/student/certificates/2/pdf` → `200`, `application/pdf`, `11,432` bytes), a valid `/certificates/verify?code=...` `Verify` link, and `Copy link`.
   * Course 1 certificate eligibility denominator reflects published lectures accurately (`0/3`).
3. **Student Learning & AI Experience:** Dashboard, notifications, results, billing, profile, YouTube lecture playback, bookmarks, resources, discussions, **`Ask AI`** lecture summarization (`200`), **Published Lesson Study Guides** (`200`), and **Adaptive Practice** session start/grading/completion (`200`) all passed.
4. **Instructor & Admin Portals:** Instructor courses, assessments, review & grading queues, grading alerts (`200`), `"Students"` metric (`6` total, `5 active`), certificate criteria setup (`200`), enrollments analytics (`200`), payout statements (`200`), Admin platform overview, people directory search, instructor approvals, `Awaiting review` course filtering (`10` → `3` pending), platform settings, and payments reconciliation all passed.

---

## 2. Test Accounts & Scope

| Role | Name | Login Email | Scope Covered |
| --- | --- | --- | --- |
| Public (Unauthenticated) | — | — | Landing page, catalog, search, course preview modals, `Apply to teach`, auth UI (`#signin`, `#signup`, `Forgot password?`), certificate verification, mobile drawer |
| Student | Alice Johnson | `alice@student.com` | Dashboard, notifications, results, billing, profile, certificates vault, PDF download, eligibility progress |
| Student | Bob Martinez | `bob@student.com` | Mobile dashboard (`375×812`), course player, bookmarks, resources, discussions, `Ask AI`, quizzes & exams, study guides, adaptive practice |
| Instructor | Sarah Jenkins | `sarah@instructor.com` | Instructor dashboard, grading alerts, courses, assessments, review & grading, certificate criteria, enrollments analytics, content & payout statements |
| Admin | Platform Admin | `admin@olp.com` | Platform overview, people & roles search, instructor approvals, courses (`Awaiting review` filter), platform & audit settings, payments reconciliation |

---

## 3. Detailed Test Cases & Results

### 3.1 Public Landing Page & Authentication UI

| Test ID | Test Case | Steps Executed | Expected Result | Observed Result | Status |
| --- | --- | --- | --- | --- | --- |
| `GUI-PUB-01` | Initial landing load & assets check | Open `https://online-learning-platform-xi-two.vercel.app/` at `1440×900` | Page title, sections, and assets load with `0` console errors | Title `Focotech — Master In-Demand Tech & Design Skills` loaded; `3` published courses fetched (`GET /api/courses` → `200`); `0` console errors | **PASS** |
| `GUI-PUB-02` | Course catalog search & reset | Search `"Database"`, click `Find courses`, then click `Show every course` | Catalog filters to matching course and resets cleanly | Filtered to `1` course (*Introduction to Databases*, `200`); `Show every course` restored all `3` courses | **PASS** |
| `GUI-PUB-03` | Certificate verification (Landing input) | Enter valid code `OLP-5-4-A881C063` and invalid code `OLP-TEST-0000` in `"Is it real? Check in one line."` | Valid shows learner/course/date; invalid shows user-friendly not-found message | `OLP-5-4-A881C063` (`200`) displayed `"Valid certificate. Alice Johnson completed Spring Boot 3 Masterclass on 3 December 2026."`; `OLP-TEST-0000` (`404`) displayed `"No certificate has this code. Check it for typos, including the dashes."` | **PASS** |
| `GUI-PUB-04` | Direct QR verification route | Navigate directly to `/certificates/verify?code=OLP-5-4-A881C063` | SPA rewrite serves app (`200`), prefills code, and auto-verifies | Returned `200`, prefilled `OLP-5-4-A881C063`, auto-verified (`GET /api/certificates/verify/OLP-5-4-A881C063` → `200`), and displayed verified card + `Download PDF` link | **PASS** |
| `GUI-PUB-05` | Course preview modals & `Enroll Now` | Open *Web Development Fundamentals*, *Introduction to Databases*, and *Spring Boot 3 Masterclass*; test at `375×812` and click `Enroll Now` signed out | Pricing, mobile preview, and signed-out `Enroll Now` redirect work cleanly | Real lectures rendered for Web Dev (`3`) and Databases (`2`); paid pricing (`₹588.82`) and free badge displayed cleanly; mobile (`375×812`) card rendered without clipping; signed-out `Enroll Now` redirected to `#signin` | **PASS** |
| `GUI-PUB-06` | `Apply to teach` CTA | Click `Apply to teach` in instructor landing section | Navigates to `#signup-teach` with `Teach` preselected | Navigated to `#signup-teach` with `"Apply to teach"` heading, `Teach` radio selected, and expertise/qualification fields rendered | **PASS** |
| `GUI-PUB-07` | Mobile navigation drawer (`375×812`) | Resize viewport to `375×812` and open hamburger menu | All nav links plus `Sign in` accessible with no overflow | Drawer opened/closed cleanly with `Courses`, `How it works`, `Teach`, `Verify a certificate`, and `Sign in` | **PASS** |
| `GUI-PUB-08` | Sign-In / Sign-Up controls & Google OAuth | Inspect `#signin`, `#signup`, `Show password`, `Keep me signed in`, `Forgot password?`, empty submit | Interactive form controls work and Google Sign-In emits `0` errors/warnings | All controls and HTML5 validation worked; `"Reset your password"` view opened; Google button rendered with `0` `[GSI_LOGGER]` errors or warnings | **PASS** |

---

### 3.2 Student Portal (`alice@student.com` & `bob@student.com`)

| Test ID | Test Case | Steps Executed | Expected Result | Observed Result | Status |
| --- | --- | --- | --- | --- | --- |
| `GUI-STU-01` | Login, navigation & core tabs (`alice@student.com`) | Sign in, open `#dashboard`, Notifications bell, `#dashboard/results`, `#dashboard/billing`, `#dashboard/profile`, then `Sign out` | All student views load (`200`) with `0` console errors and clean sign-out | `POST /api/auth/login` → `200`; all tabs loaded (`200`) with `0` console errors; `Sign out` cleared session cleanly | **PASS** |
| `GUI-STU-02` | Certificates vault & PDF download (`alice@student.com`) | Open `#dashboard/certificates`, inspect `OLP-5-4-A881C063`, click `Download PDF`, inspect `Verify` & `Copy link` | `Download PDF` downloads `application/pdf`; `Verify` points to `/certificates/verify?code=...` | `Download PDF` returned `200` (`Content-Type: application/pdf`, `11,432` bytes, `certificate-OLP-5-4-A881C063.pdf`); `Verify` linked to `.../certificates/verify?code=OLP-5-4-A881C063`; `Copy link` succeeded | **PASS** |
| `GUI-STU-03` | Certificate eligibility count (`alice@student.com`) | Inspect `"In progress"` card for *Web Development Fundamentals* | Lesson total matches published lectures (`0/3`) | Displayed `"Completed 0.0% of lessons (0/3), but 100.0% is required"` | **PASS** |
| `GUI-STU-04` | Course player, bookmarks, discussions & `Ask AI` (`bob@student.com`) | Open `#dashboard/course/1`, toggle `Bookmark`, check `Resources` & `Discussions`, click `Ask AI` → `"Summarise this lecture"` | Video plays, bookmark persists, and AI returns lecture summary | YouTube embed loaded (`200`); `Bookmark` toggled off & on (`200`); `Discussions` loaded (`200`); `Ask AI` (`POST /api/student/ai/summarize` → `200`) returned structured summary | **PASS** |
| `GUI-STU-05` | Quizzes & Exams listing (`#dashboard/assessments/1`) | Open `Quizzes & exams`, open `[QA] HTML foundations quiz` | Quiz/exam list and `"Before you start"` screen render | Listed quizzes and upcoming exam; `"Before you start"` displayed question count, timer, pass mark (`5`), and `Start quiz` | **PASS** |
| `GUI-STU-06` | Learning Tools: Study Guides & Adaptive Practice (`bob@student.com`) | Open `#dashboard/tools`; inspect `"Published lesson study guide"`; run `Start practice` → answer `FALSE` → `Finish practice` | Study guides load cleanly; adaptive practice grades answer and completes session | `GET /api/student/lessons/study-guides?courseId=1` returned `200` (`"No published guides for released lessons"`); Adaptive practice graded `FALSE` (`"Correct · 5 / 5"`, `200`) and finished (`"Practice complete · 1 questions served · COMPLETED"`) | **PASS** |
| `GUI-STU-07` | Mobile authenticated layout (`375×812`, `bob@student.com`) | Resize `#dashboard` to `375×812` | Dashboard cards adapt cleanly without horizontal overflow | Dashboard stat and course cards fit cleanly with zero horizontal overflow | **PASS** |

---

### 3.3 Instructor Portal (`sarah@instructor.com`)

| Test ID | Test Case | Steps Executed | Expected Result | Observed Result | Status |
| --- | --- | --- | --- | --- | --- |
| `GUI-INS-01` | Login, Dashboard `"Students"`, Courses & Grading Alerts | Sign in and inspect `#dashboard` cards & `"Recent grading alerts"` | Student count, courses, and grading alerts load (`200`) | `"Students"` card displayed **`6`** (`5 active · 4% completion`, `200`); `"Recent grading alerts"` (`200`) showed `"No alerts."`; `"Courses"` (`6`, `1 published`) loaded cleanly | **PASS** |
| `GUI-INS-02` | Courses, Assessments, Review & Certificate Criteria | Open `#dashboard/courses`, `#dashboard/assessments`, `#dashboard/review`, and `#dashboard/courses/5/certificate` | All management views and completion criteria render (`200`) | All `6` courses, `Quizzes` / `Question bank` / `Exams`, grading queues (`200`), and certificate criteria (`0%` lessons, `50%` quiz score) loaded cleanly | **PASS** |
| `GUI-INS-03` | Enrollments Analytics (`#dashboard/analytics`) | Open `#dashboard/analytics` (`Enrolments` tab) and toggle `"Show as table"` | Enrollment metrics, chart, and table load (`200`) | `GET /api/instructor/analytics/enrollments?interval=WEEKLY&days=90` returned `200` (`Enrolments: 6`, `Active students: 5`, `Completion rate: 4%`, bar chart, `"Show as table"`, and per-course stats) | **PASS** |
| `GUI-INS-04` | Content & Payout Statements (`#dashboard/tools`) & Sign Out | Open `#dashboard/tools` (AI suggestions, upload, declarations, challenges, payout statements), then `Sign out` | Sections and payout statements load; sign-out succeeds | AI suggestions, upload UI, quizzes (`200`), and `5` payout statements (`GET /api/instructor/payout-statements?page=0&size=20` → `200`) loaded; `Sign out` returned `200` | **PASS** |

---

### 3.4 Admin Portal (`admin@olp.com`)

| Test ID | Test Case | Steps Executed | Expected Result | Observed Result | Status |
| --- | --- | --- | --- | --- | --- |
| `GUI-ADM-01` | Login & Platform Overview (`#dashboard`) | Sign in and inspect overview stats & `"Instructor performance"` | Overview metrics and instructor table load (`200`) | Stats (`Users: 20`, `Active courses: 3 (10 in total)`, `Enrolments: 22`, `Revenue: ₹10,437.70`) and instructor table loaded (`200`) | **PASS** |
| `GUI-ADM-02` | People & Roles (`#dashboard/people`) user search | Search `"alice"` in user directory | Directory filters to matching user | `GET /api/admin/users?search=alice&page=0&size=10` (`200`) returned `1 matching accounts`: `Alice Johnson (alice@student.com · #4)` | **PASS** |
| `GUI-ADM-03` | Approvals & Platform/Audit (`#dashboard/approvals`, `#dashboard/platform`) | Open Approvals and Platform & Audit tabs | Pending instructor queue and platform settings render (`200`) | `2` pending instructor applications (`200`) and Settings / Communications / Integrations / Privacy & Data / Audit log tabs (`200`) rendered cleanly | **PASS** |
| `GUI-ADM-04` | Courses & `Awaiting review` filter (`#dashboard/courses`) | Load courses and select `Awaiting review` radio filter | Course list filters from `10` total to `Pending review` subset | `GET /api/admin/courses?status=pending_review&page=0&size=9` (`200`) filtered cleanly to `3` pending courses (*Software Engineering*, *Automated Instructor FR Verification Course v2*, *Python for Beginners*) | **PASS** |
| `GUI-ADM-05` | Payments & Reconciliation (`#dashboard/payments`) & Sign Out | Open `#dashboard/payments`, inspect metrics, orders & refunds tables, then `Sign out` | Reconciliation metrics, orders, and refunds load; sign-out returns to `#signin` | Reconciliation (`Gross volume: ₹11,686.70`, `Platform revenue: ₹579.20`), orders (`200`), and refunds (`200`) loaded cleanly; `Sign out` returned to `#signin` | **PASS** |

---

## 4. Regression Fixes Verified Live

| Area | Verification Outcome |
| --- | --- |
| `/certificates/verify?code=...` direct route | **Verified Fixed** (`200`, prefills code & auto-verifies) |
| Student Certificate `Download PDF` | **Verified Fixed** (`200`, `application/pdf`, `11,432` bytes) |
| Student `Verify` link target | **Verified Fixed** (points to `/certificates/verify?code=...`) |
| Course 1 certificate lesson denominator | **Verified Fixed** (displays `0/3` matching published lectures) |
| Student Study Guides (`#dashboard/tools`) | **Verified Fixed** (`GET /api/student/lessons/study-guides?courseId=1` → `200`) |
| Instructor Dashboard grading alerts | **Verified Fixed** (`4× HTTP 200`, `"No alerts."`) |
| Instructor Dashboard `"Students"` card | **Verified Fixed** (`200`, displays `6`) |
| Admin `Awaiting review` course filter | **Verified Fixed** (filters to `3` pending courses) |
| `CourseModal` paid pricing & `Enroll Now` | **Verified Fixed** (`₹588.82`; signed-out redirects to `#signin`; mobile card clean) |
| `Apply to teach` & Mobile `Sign in` | **Verified Fixed** (`#signup-teach` preselects `Teach`; mobile drawer shows `Sign in`) |
| Google Sign-In & `/vite.svg` favicon | **Verified Fixed** (`0` console errors/warnings in Public & Student sessions) |

---

## 5. Summary

All tested workflows across **Public Landing & Auth**, **Student Learning & AI Tools**, **Certificate Issuance, PDF Download & QR Verification**, **Instructor Course/Assessment/Analytics Management**, and **Admin Governance & Payments** were verified on `https://online-learning-platform-xi-two.vercel.app/` (`6bfff9a`).
