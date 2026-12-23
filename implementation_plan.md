# MySlate — Option B Implementation Plan (K–3 Private AI Tutor Startup Pivot)

**Selected Strategy:** **Option B Only** — Spin out and reposition **MySlate** exclusively as a focused, consumer-scale 1-on-1 private AI tutor helping young children (ages 4–9) master **reading, writing, and arithmetic** (aligned with YC Fall 2026 RFS #1: *"The Privatter"*), powered by MySlate's adaptive IRT/ELO mastery engine while archiving/sunsetting the adult MOOC marketplace surface.

Detailed product & architecture rationale: [yc-privatter-k3-tutor-strategy.md](file:///d:/Project/MySlate/Documentation/plans/yc-privatter-k3-tutor-strategy.md).
Enterprise LMS v1 preservation: Tag commit `87f5024` (post-Phase 2 & Render deploy merge) as `archive/lms-v1-snapshot` before stripping MOOC UI/routes from active user journeys.

> [!IMPORTANT]
> **Schema & Secret Constraints (`AGENTS.md`)**
> - Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate`; every schema or seed change must be updated synchronously in [db/01-schema.sql](file:///d:/Project/MySlate/db/01-schema.sql), [db/02-indexes.sql](file:///d:/Project/MySlate/db/02-indexes.sql), [db/03-seed.sql](file:///d:/Project/MySlate/db/03-seed.sql), and additive non-destructive Flyway migrations (`V18+`).
> - `backend/src/main/resources/application.properties` must never be modified with secrets printed, staged, or committed.
> - **COPPA / GDPR-K Privacy Constraint:** Child learner profiles must contain **zero email/phone PII** and no public leaderboard exposure; only anonymized profile tokens enter `ai-service` prompts and logs.

---

## Option B Module Disposition (What Stays vs. What Archives)

| Codebase Layer | Disposition under Option B | Rationale |
| :--- | :--- | :--- |
| **Core Mastery & Spacing** ([MasteryService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/MasteryService.java), [AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java)) | **Keep & Extend (P0 Core)** | ELO $\theta/\beta$ skill tracing, weighted `QuestionSubtopic`, and `halfLifeDays` spaced repetition form the private tutor brain. |
| **Python AI Microservice** ([adaptive_ai.py](file:///d:/Project/MySlate/ai-service/adaptive_ai.py), [gemini_rotator.py](file:///d:/Project/MySlate/ai-service/gemini_rotator.py), [app.py](file:///d:/Project/MySlate/ai-service/app.py)) | **Keep & Stabilize (P0 Core)** | Drives mistake diagnosis (`/adaptive/diagnose-mistake`), targeted drill generation, and future voice/stroke feedback. |
| **Auth, Security & Platform Governance** (`AuthService`, `JwtAuthenticationFilter`, [AdminPlatformConfigService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminPlatformConfigService.java)) | **Keep & Repurpose** | Reused for Parent accounts (`PARENT`), admin safety toggles, retention enforcement, and SSRF-safe health checks. |
| **Gamification Streaks & Badges** ([StudentGamificationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/StudentGamificationService.java)) | **Keep Streaks/Badges; Disable Leaderboards** | Motivation loops (daily streak + milestone badges) stay on; public peer leaderboards are locked off for child safety. |
| **Family Subscriptions** (`PaymentSubscriptionService`, `StripePaymentService`) | **Simplify to Single Family Plan** | Keep recurring subscription checkout for parents; retire multi-tier instructor split settlement UI. |
| **Evaluation Framework** (`eval/`, [eval-paramters.txt](file:///d:/Project/MySlate/eval/eval-paramters.txt)) | **Repurpose to K–3 Tutor Evals** | Benchmark misconception accuracy, child-safe guardrail block rate, mastery gain ($\Delta\theta$), and unit cost/session. |
| **MOOC Marketplace, Payouts & Proctoring** (course storefront, instructor KYC/bank payouts, promo coupons, webcam exam monitoring) | **Archive / Sunset from Public UI** | Preserved in `archive/lms-v1-snapshot` and gated behind internal curriculum tooling only — never shown to parents/kids. |

---

## Executive Gap Summary (Option B Target State)

| Area | Current State Observed | Option B Target Architecture |
| :--- | :--- | :--- |
| **Product Identity & Landing** | Adult Udemy-style MOOC ("Focotech" + course cards, instructor onboarding, coupons). | **MySlate** — Parent-trusted K–3 Private AI Tutor (`/` parent landing, `/parent` mastery & billing, `/slate` distraction-free child studio). |
| **Account & Privacy Model** | Flat `student` / `instructor` / `admin` roles with email/phone/Google OAuth on every learner ([AuthService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AuthService.java)). | **Parent-Buyer / Child-Learner**: Parent owns auth + subscription (`PARENT` role); Child selects a zero-PII `child_profiles` avatar + PIN inside parent session. |
| **AI Service Runtime** | [gemini_rotator.py](file:///d:/Project/MySlate/ai-service/gemini_rotator.py) uses invalid `gemini-3.x` strings with slow retries; `LlmOrchestrationService` / `FlaskInstructorAiClient` contract mismatch (`BUG-36`); 5/8 Python tests fail on missing deps; BYOK/auth missing (`BUG-37`). | Live Gemini model chain (`GEMINI_MODELS` env var), unified `app.ai.service-url`, HMAC internal service auth, tiered caching (serving ~80% deterministic turns locally). |
| **Diagnostic Adaptive Engine** | [AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java#L130-L133) rotates away from failed subtopics (`diverseCandidates`) instead of isolating errors; [LearningToolsPage.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/student/pages/LearningToolsPage.jsx) renders plain dropdown/MCQ forms. | **Diagnostic Subtopic Isolation Loop**: detect misses (`>= 2` or conceptual block), diagnose *why* (e.g., borrowing error `42 - 17 = 35`, `b`/`d` reversal, silent-`e`), drill atomic sub-skill, report progress to parent. |
| **Multimodal Interaction** | Text/MCQ forms + lecture video embeds only. | **Voice-First Reading** (mic read-aloud + word highlighting + phoneme hints), **Writing Canvas** (touch/stylus letter tracing & spelling), **Visual Arithmetic** (number lines / base-10 blocks). |
| **Security & Child-Safe Guardrails** | `ai-service/app.py` routes lack auth, `topK` bounds, prompt escaping, and child reading-level / COPPA PII boundaries. | Shared `AiGuardrailService` + `ai-service/guardrails.py`: zero-PII scrubber, prompt-injection block, age-4–9 reading-level/topic filter, deterministic refusal of unsafe/spoiler replies. |
| **Evals Framework** | [eval/eval-paramters.txt](file:///d:/Project/MySlate/eval/eval-paramters.txt) is a 22-line text note; zero runnable evals exist. | Automated `eval/run_evals.py` measuring K–3 misconception diagnosis accuracy, zero-PII guardrail pass rate, $\Delta\theta$ learning velocity, and marginal cost per child session. |

---

## Phase 1 — Core Database Integrity, Auth & Platform Security (`COMPLETED — PR #9 Merged at fb87535`)

- Fixed seeded persona IDs (`db/03-seed.sql`), made Flyway migrations non-destructive (`V1+`), protected `application.properties` via `.dockerignore`, switched `AdminService.deleteCourse` to soft-delete (`BUG-01`–`BUG-04`, `BUG-35`).
- Enforced paid checkout verification, blocked self-publishing (`DRAFT`->`PUBLISHED`), secured `/api/storage/**` and `/media/**`, fixed webhook fail-closed secrets, RBAC permissions, OTP 4xx handling, lowercase email uniqueness, and auth rate limits (`BUG-05`–`BUG-17`, `BUG-24`, `BUG-29`).
- **Pivot Checkpoint:** Enterprise LMS v1 preserved via `archive/lms-v1-snapshot` at `87f5024` (after Phase 2 stabilization & Render deploy alignment).

---

## Phase 2 — Shared Backend Stabilization & MOOC Surface Freeze (`COMPLETED — PR #10 & PR #11 Merged at 87f5024`)

**Goal:** Land only the shared infrastructure/correctness fixes from Issue `#5` that protect the startup backend, and formally freeze/close adult-MOOC frontend expansion (`CourseCatalogService` storefront upsells, instructor payout/bank KYC onboarding).

### 2.1 Shared Infrastructure & Data Hygiene (`Keep Only Core Fixes`)
- **Rewire Caffeine Caching & Honest Stats (`BUG-27`):** Wire [CatalogSnapshotProvider.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/CatalogSnapshotProvider.java) (`publishedCatalog` / `courseSnapshot`) with `@CacheEvict`, remove `findAll()` table scans, and return `null` instead of hardcoded `4.8` defaults when unreviewed.
- **Admin Safety, Sort Whitelist, Subscription Parity & Completion Math (`BUG-18`, `BUG-19`, `BUG-22`, `BUG-25`, `BUG-26`):**
  - Expose runtime toggles on [AdminPlatformConfigService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminPlatformConfigService.java) (`isAiAssistantEnabled()`, `isGamificationEnabled()`), add `@Scheduled` retention enforcement, and replace naive URL prefix checks in `checkIntegrationHealth` with SSRF-safe host/IP validation.
  - Whitelist `sortBy` in [AdminService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdminService.java) (`BUG-19`).
  - Remove `0 -> 499.0` default price fallback in [RazorpayPaymentModal.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/components/RazorpayPaymentModal.jsx) (`BUG-25`), fix tax label (`18%`, `BUG-22`), fixed-coupon NPE (`BUG-20`), bank regex parity (`BUG-23`), and combined curriculum progress (`BUG-26`) so shared core entities remain defect-free.

### 2.2 De-Scope MOOC Storefront Work
- Do **not** build new public marketplace features, multi-instructor revenue-split enhancements, or proctored exam workflows in subsequent phases; treat adult catalog/instructor/exam controllers strictly as frozen legacy/internal endpoints to be pruned or hidden behind admin flags in Phase 4.

**Verification Gate (Phase 2):**
- `cd backend && mvn test -B` -> 0 failures; `cd frontend/slate-react && npm run build` -> 0 errors.

---

## Phase 3 — AI Service Stabilization, Child-Safe Guardrails & Diagnostic Subtopic Engine (`COMPLETED at 3f9bfcc; Remediated in Phase 3.5`)

**Goal:** Make Python `ai-service` reliable, lock every AI boundary with COPPA/child-safe guardrails, and build the adaptive misconception-diagnosing engine calibrated for K–3 atomic skills.

### 3.1 Make `ai-service` Operational & Tiered for Scale (`BUG-36`, `BUG-37`)
- **Fix Gemini Pipeline & Latency Budget ([gemini_rotator.py](file:///d:/Project/MySlate/ai-service/gemini_rotator.py), [synthesizer.py](file:///d:/Project/MySlate/ai-service/synthesizer.py)):**
  - Replace non-existent `gemini-3.x` model strings with valid configurable models (`GEMINI_MODELS`, e.g., `gemini-2.5-flash`, `gemini-2.5-flash-lite`), move API keys into `x-goog-api-key` headers, and enforce strict retry deadlines inside Spring timeouts.
  - Standardize `app.ai.service-url` as base URL (`http://localhost:8000`) in [LlmOrchestrationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/LlmOrchestrationService.java) and fix Python dependencies ([ai-service/requirements.txt](file:///d:/Project/MySlate/ai-service/requirements.txt)), `topK` bounds, and sanitized error responses (`BUG-36`, `BUG-37`).
- **Low-Cost Tiered Routing ("At Consumer Scale"):** Serve deterministic mastery selection (`MasteryService`), cached phonics/syllable audio clips, and structured arithmetic checks locally without LLM calls (~80% target local handling), calling LLMs only for novel errors or dynamic scaffolding.

### 3.2 Child-Safe & Security Guardrails (`ai-service/guardrails.py` + Java `AiGuardrailService`)
1. **Service-to-Service Auth:** Enforce `X-AI-Service-Token` (`AI_SERVICE_SECRET`) on all non-`/health` routes in [ai-service/app.py](file:///d:/Project/MySlate/ai-service/app.py).
2. **Zero-PII & Prompt-Injection Defense:**
   - Scrub child names/aliases, parent emails, phone numbers, and API keys before prompts leave Java or enter [rag_service.py](file:///d:/Project/MySlate/ai-service/rag_service.py) / [context_pyramid.py](file:///d:/Project/MySlate/ai-service/context_pyramid.py).
   - Escape delimiter tags (`<system>`, `</lecture_transcript>`, `</student_attempt>`) and reject jailbreak patterns as structured `GUARDRAIL_BLOCKED` events.
3. **Child-Safe Pedagogy & Reading-Level Guard:**
   - Bound tutor output vocabulary/tone for ages 4–9, prohibit external URLs/links, block non-educational chat drift, and enforce **scaffolding-not-spoilers** (give gentle step hints instead of immediately printing the final answer).

### 3.3 3-Stage Diagnostic & Subtopic-Isolation Mastery Engine
Layer misconception diagnosis cleanly onto [MasteryService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/MasteryService.java), [AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java), and [adaptive_ai.py](file:///d:/Project/MySlate/ai-service/adaptive_ai.py):

```
Child attempts skill item (e.g., Arithmetic "42 - 17" or Reading "cake")
  │
  ├─► Stage 1: IRT/ELO Mastery Update (MasteryService) + Attempt History
  │
  ├─► Stage 2: Deterministic + AI Misconception Diagnosis (/adaptive/diagnose-mistake)
  │     ├─ Arithmetic bugs: missing regrouping/borrowing (`42 - 17 = 35`), carry-place shift
  │     ├─ Reading/Writing bugs: silent-`e` omission, `th`/`ch` digraph, `b`/`d` reversal
  │     └─ Emit `{ misconceptionTag, whyItHappened, isolatedMicroSkill, gentleHint }`
  │
  └─► Stage 3: Adaptive Subtopic-Isolation Mode
        ├─ Override `diverseCandidates` suppression on consecutive misses (`>= 2` or low theta)
        ├─ Lock session onto the isolated micro-skill with stepped visual/phoneme hints
        └─ Aggregate plain-English Strengths vs. Focus Gaps for the Parent Dashboard
```

- **Schema Additions (`V18__adaptive_diagnostics.sql` + [db/01-schema.sql](file:///d:/Project/MySlate/db/01-schema.sql)):** Add `misconception_tag`, `diagnosed_reason`, `isolated_concept`, and `remediation_mode` on `adaptive_served_questions` / `adaptive_quiz_sessions`.

**Verification Gate (Phase 3):**
- Python suite (`cd ai-service && python -m unittest discover -s . -p "test_*.py" -v`) passed locally (31 tests), and backend suite (`cd backend && mvn test -B`) passed (2,327 tests). *Post-merge audit:* while unit tests passed, `ai-service` was not yet packaged/deployed, auth failed open without a secret, and the K–3 algorithms still reflected adult CAT defaults — all remediated in **Phase 3.5** below.

---

## Phase 3.5 — Remediation & K–3 Algorithmic Recalibration (`COMPLETED — PRs #13–#15, #24–#27`)

**Goal:** Make `ai-service` deployable and fail-closed, close child-safety holes, land zero-PII child learner schema (`V19`–`V23`), and rebuild the mastery/classifier algorithms specifically for ages 4–9.

### 3.5.0–3.5.2 Deployment, Schema & Child-Safety Hardening (`PR #13`, `PR #14`, `PR #15`)
- **Step 0 — Unbreak Production (`3deeddf`, `PR #13`):** Added `ai-service/Dockerfile`, `gunicorn.conf.py`, and `olp-ai-service` in [render.yaml](file:///d:/Project/MySlate/render.yaml); inverted auth to fail closed when `AI_SERVICE_SECRET` is blank; held a `3500ms` Python / `<= 5s` Java latency budget; added Micrometer fallback counters (`ai.service.fallback`); added cold-start `/actuator/health` warm ping.
- **Step 1 — Parent/Child Learner Schema (`2f91d9d`, `PR #14`, `V19__parent_child_learners.sql`):** Added `parent` role (`chk_users_role`), zero-PII `child_profiles`, short-lived `child:<id>` JWTs confined to `/api/slate/**`, `family_subscriptions`, `child_safety_events`, `subtopics.band` (`4-5`/`6-7`/`8-9`), per-skill mastery columns, and platform-level `gamification.leaderboard_enabled = false`.
- **Step 2 — Child-Safety Guardrails (`cb11d24`, `PR #15`, `V20__adaptive_session_paused.sql`):** Added `CHILD_DISTRESS` warm reply + parent alert + `PAUSED` session status; closed single-character spoiler & `diagnosedReason` leaks; scrubbed `correct_answer` and `skill_name` before prompts; added international phone redaction, age-band reading-level caps, and v2 nonce + SHA-256 body-hash `X-AI-Service-Token`.

### 3.5.3–3.5.4 K–3 Algorithmic Foundations & Shared Classifier (`PR #24`, `PR #25`/`#26`, `PR #27`)
- **Step 3 — Adaptive Engine (`beb2daa`, `PR #24`, `V21__adaptive_engine_k3.sql`):** Externalized tuning into `K3TuningProperties`; developmental `theta_0` priors and band `P*` (`0.85`/`0.80`/`0.75`) with asymmetric `infoGain`; per-subtopic isolation trigger; 2-correct + latency + hysteresis (`theta > -0.20`) exit; `RAPID_GUESS` / `FATIGUE` / `CAREFUL` evidence classes + `restSuggested`; retrievability-weighted spacing capped at `30/60/90` days; **Remediation Ladder (`0` frontier -> `1` isolate -> `2` `prereq(s)` via `Subtopic.parent`/`findNeighbors` -> `3` `scaffold: true` manipulative)** with `CONFIDENCE_RESTORE` (`countsTowardLength: false`); `@Version` optimistic locking and single-pending-item guard.
- **Step 4 — Shared Rule Table & Place-Value Traces (`bc1c545`, `PR #25` / `PR #26`, `V22__adaptive_probe.sql`):** Canonical `backend/src/main/resources/k3/k3-misconception-rules.v1.json` mirrored at `ai-service/k3/` with checksum + 44-fixture parity tests (`eval/datasets/k3-classifier-fixtures.jsonl`); early `CORRECT` guard; digit-vector column trace simulators resolving `42 - 17 -> 35` (`AMBIGUOUS_REGROUPING` + `/probe` disambiguating question) and `102 - 17 -> 95` (`SUBTRACTION_BORROW_ACROSS_ZERO`); `×`/`÷`, word problems, vowel teams, grapheme-aware digraphs (`school -> skool`), and versioned cache keys.
- **CI & K–3 Seed Prerequisite (`5f6121c`, `PR #27`, `V23__seed_k3_arithmetic.sql`):** Added required `ai-service-tests` job to [.github/workflows/ci.yml](file:///d:/Project/MySlate/.github/workflows/ci.yml), seeded published free course `K-3 Arithmetic Foundations` (11 banded skills, `parent_id` links, 44 tagged questions, mirrored in [db/03-seed.sql](file:///d:/Project/MySlate/db/03-seed.sql)) with `K3ArithmeticSeedTest`, and split `BUG-34` vs `BUG-39`.

**Verification Gate (Phase 3.5):**
- Python suite: **87/87 passed**; Backend suite: **2,498 tests** (2,495 local sandbox / full pass in CI with PostgreSQL 16 + Flyway `V1`–`V23`).

---

## Phase 4 — Parent/Child Accounts, "MySlate" Kids Studio & Multimodal Tutor (`COMPLETED — PRs #29–#33, #36–#37; Follow-Ups in PRs #45, #48, #50`)

**Goal:** Rebuild the product surface 100% around Option B (**MySlate — Private K–3 AI Tutor**): React Router v7 navigation, `"Focotech"` -> `"MySlate"` identity (`BUG-33`), Parent Dashboard on `V19`/`V20` APIs, and the 3 multimodal tutor experiences wired directly to the **Phase 3.5 remediation ladder** and **seeded `V23`/`V24` K–3 skill trees**.

### 4.1 Phase 4A Split (`#18` — `COMPLETED`)
- **4A-1 Rebrand (`BUG-33`, `PR #29` merged at `b7f3a93`, `283e03d`):** Replaced legacy `"Focotech"` strings across frontend, backend, email templates, PDFs, `application.properties.example`, and `render.yaml` (`MAIL_FROM_NAME: "MySlate"`).
- **4A-2 Routing & Auth (`BUG-28`, `BUG-30`–`BUG-32`, `BUG-34`, `PR #30` merged at `6098852`, `e55ddb8`):** Migrated [App.jsx](frontend/slate-react/src/App.jsx) to React Router v7 `<BrowserRouter>` (`/`, `/parent/*`, `/slate/*`, `/internal/skills/*`, `/dashboard/*`, `/payments` admin-only) with legacy `#` redirects, `rememberMe` storage split, mount JWT validation, narrowed 401 exclusions, sign-out navigation, real `CourseModal` metadata, and `BillingPage.jsx` print race fix.
- **Phase 3.5 Docs Sync (`#23`, `PR #31` merged at `19c6351`, `cf5ce3b`):** Synced `implementation_plan.md` and `bugs.md` (`BUG-40`–`BUG-50`).
- **4A-3 Parent Surface (`#18`, `PR #32` merged at `4e74e92`, `2224f17`):** Shipped Warm Radiant parent landing page (`/`), parent dashboard APIs (`ParentDashboardController`: `/api/parent/courses`, `/api/parent/children/{childId}/mastery`, `/api/parent/subscription`), zero-PII child profile & PIN management (`ParentController`), and `child_safety_events` alert acknowledgment (`ParentSafetyController`).
- **4A-4 Child Studio & Visual Arithmetic MVP #1 (`#18`, `PR #33` merged at `2685016`, `87aed70`):** Shipped distraction-free `/slate` studio with tap targets, streaks/stickers (`leaderboardEnabled = false`), base-10 blocks and number-line manipulatives, and all 5 backend-driven adaptive states:
  1. Ladder Level 3 (`scaffold: true` + `interactionCompleted`)
  2. Disambiguating Probe (`followUpProbe` + `POST /api/slate/sessions/{id}/probe`)
  3. Fatigue Break (`restSuggested`)
  4. Distress Pause (`PAUSED`)
  5. Easy-Win Item (`countsTowardLength: false`, does not advance progress bar)

### 4.2 Subsequent Multimodal Loops (`#19`, `#20` — `COMPLETED`)
1. **Reading Coach (Voice-First + Phonics Cues — MVP #2, `#19`, `PR #36` merged at `9337fe9`, `6a080f4`):** Uses browser Web Speech API read-aloud capture + Web Speech synthesis (zero raw audio uploaded or stored), phonics chunk cues, and `VOICE_INPUT` safety event logging. Connected to `MasteryService` + `V24` curriculum with whole-word matching (`#39`) in `PR #48` (`d609f4a`).
2. **Writing Studio & Admin Skill Seeder (Touch/Canvas Tracing — MVP #3, `#20`, `PR #37` merged at `cc85d21`, `75bd0f0`):** Digital slate canvas (`pointer` pad + local-only paper preview via `URL.createObjectURL`, never uploaded), `b`/`d`/`p`/`q` reversal detection, `WRITING_INPUT` safety logging, and `/internal/skills/*` admin curriculum editor. Hardened with full-shape stroke checks (`#38`) in `PR #45` (`4711356`) and connected to `MasteryService` + `V24` curriculum (`#39`) in `PR #48` (`d609f4a`).

**Verification Gate (Phase 4):**
- Rebrand, `npm run build`, unit tests (`node --test`), mocked Playwright UI suite, and full-stack Docker Compose Playwright E2E suite all pass in required CI (`PR #50`, `e0c0c51`).

---

## Phase 5 — K–3 Outcome Evals (`eval/`), Unit-Cost Telemetry & Pilot Launch (`COMPLETED — PRs #34, #35; Hardened in PRs #46, #47, #49, #50`)

**Goal:** Turn `eval/eval-paramters.txt` into an automated K–3 tutor quality gate, verify low marginal cost per child, align infra/coverage, and instrument the 10–20 family pilot.

### 5.1 K–3 Focused Evaluation Suite (`#21`, `PR #34` merged at `7981745`, `0070b4b`; hardened in `PR #47`)
Shipped runnable [eval/run_evals.py](eval/run_evals.py) + versioned datasets (`eval/datasets/*.jsonl`) generating JSON/Markdown scorecards (`eval/reports/k3-eval-report.json`, [eval/reports/k3-eval-report.md](eval/reports/k3-eval-report.md)):
1. **K–3 Diagnostic & Multi-Band Reading-Level Gate:** 44 golden classifier fixtures enforcing `exactAccuracy = 1.0`, `noSpoilerHintRate = 1.0`, reading-level checks across **all 3 bands** (`4-5`, `6-7`, `8-9`: `108/108`), and `inProcessP95LatencyMs = 2.674ms`.
2. **Held-Out Zero-LLM Coverage (non-circular):** 20 realistic items including novel answers (`16/20` = `0.80` deterministic, `4` escalating to LLM, estimated `$0.108`/active child/month blended cost).
3. **Child-Safe Guardrail & Zero-PII Red Team:** 22 adversarial & benign look-alike cases (`blockAndRedactionPassRate = 1.0`, `falsePositivesOnBenignLookAlikes = 0`).
4. **Real Java Adaptive Engine Gate:** Enforced directly in CI (`AdaptiveRemediationLadderTest`, `K3AdaptiveAlgorithmsTest`) rather than duplicated in Python.

*Scope note:* Deterministic `--mode ci` makes **zero live LLM calls**. Hallucination rate and real Tier-1 latency/cost require the optional live-model eval (see Remaining Launch Items below).

### 5.2 Infra, Coverage & Real-Family Pilot Instrumentation (`#22`, `PR #35` merged at `6edbd39`, `33f92eb`)
- **Full-Stack Docker Compose ([docker-compose.yml](docker-compose.yml)):** Runs `redis`, `db` (Flyway `V1`–`V25` single source of truth; removed duplicate `db/0*.sql` init mount), `ai-service` (`8000`), `backend` (`8080`), and `frontend` (`3000`) with healthchecks.
- **Coverage & Code Hygiene (`BUG-38`, `BUG-39`):** Aligned [check-payment-coverage.py](backend/scripts/check-payment-coverage.py) with JaCoCo `com/olp/config/**` exclusions in `backend/pom.xml`, cleaned the 21 empty `catch` blocks across backend services (`CourseCatalogService`, `ExamService`, `ExamActivityLogService`, `VideoStorageService`, `VideoTranscodeService`, `DateTimeParseUtils`, etc.).
- **Pilot Metrics Endpoint:** Initial `/api/admin/pilot/summary` (`PilotTelemetryController.java`), subsequently upgraded to true cohort retention, $\Delta\theta$ per practice hour, digest opens, and isolated child AI token cost in `PR #49` (`V25`).

---

## Post-Phase 5 Audit Remediation (`#38`–`#44` — `COMPLETED`, `main @ e0c0c51`)

| PR | Issue | Merge / Commits | Status | What Landed |
| :--- | :--- | :--- | :--- | :--- |
| **PR #45** | `#38` | `4711356` (`b625fc6`) | **Merged** | Full-shape `b`/`d`/`p`/`q` stroke evaluation in `strokeAnalysis.js`; rejects empty canvas and unclear strokes (`NOTHING_TO_CHECK`, `STROKE_UNCLEAR`); added `node --test` unit test step to CI. |
| **PR #46** | `#44` | `506308c` (`309f427`..`75f2601`) | **Merged** | `ai-service /health` exposes `telemetryStore` (`redis` vs `memory`) and `workers`; multi-worker warning in [gunicorn.conf.py](ai-service/gunicorn.conf.py) without `REDIS_URL`; Compose fixes (`AUTH_REDIS_URL`, `SPRING_DATA_REDIS_URL`, `BACKEND_URL`, `MANAGEMENT_HEALTH_MAIL_ENABLED=false`); added [ops/post_deploy_smoke.py](ops/post_deploy_smoke.py); added Redis docs in [render.yaml](render.yaml). |
| **PR #47** | `#42` | `26a54a7` (`db42120`) | **Merged** | Multi-band reading-level gate (`4-5`, `6-7`, `8-9`), non-circular `k3-heldout-realistic.jsonl` (20 cases, `0.80` zero-LLM), expanded 22-case `k3-safety-redteam.jsonl` with benign look-alikes, and required `eval/run_evals.py --mode ci` CI step. |
| **PR #48** | `#39` | `d609f4a` (`21ea581`) | **Merged** | Added `V24__seed_k3_reading_writing.sql` (mirrored in `db/03-seed.sql`: `K-3 Reading Foundations` + `K-3 Writing Foundations`, 11 banded skills, 22 tagged `SHORT_ANSWER` items); wired `SlateReadingController` and `SlateWritingController` to `MasteryService` (`responseSeconds`, safety-blocked attempts excluded); fixed substring match (`"scared"` matching `"red"`) with whole-word regex `matchesWholeWord`. |
| **PR #49** | `#40` | `2fb5388` (`f07755d`) | **Merged** | Added [V25__pilot_metrics_history.sql](backend/src/main/resources/db/migration/V25__pilot_metrics_history.sql) (mirrored in `db/01-schema.sql`, `db/02-indexes.sql`: `ai_token_usage.child_profile_id`, `mastery_snapshots`, `parent_digest_events`); true cohort D7/D30 return, 10-min daily completion, $\Delta\theta$/practice hour, parent digest open/comprehension tracking, isolated child vs legacy AI cost, `null` denominators (never fake `0`); fixed `child_profiles.active` -> `is_active`; added `PilotTelemetryPostgresIntegrationTest`. |
| **PR #50** | `#43` | `e0c0c51` (`d418419`, `74a8026`, `c0bf366`) | **Merged** | Added Playwright mocked UI (`slate-parent-child.mocked.spec.js`) and full-stack Docker Compose E2E (`fullstack-parent-child.spec.js`) to required CI gate; fixed PostgreSQL 500 in `SubtopicRepository.findPublishedCoursesWithBandedSubtopics` (`DISTINCT` + `ORDER BY` replaced with `EXISTS` subquery); serialized container validation before E2E to avoid parallel Docker builds; asserted zero app HTTP errors. |

---

## Current Verification Snapshot (`main @ e0c0c51`)

- **Backend & DB CI:** PostgreSQL 16 + Flyway `V1`–`V25` (including `PilotTelemetryPostgresIntegrationTest`, `K3ArithmeticSeedTest`, `K3ReadingWritingSeedTest`, `AdaptiveRemediationLadderTest`, `K3AdaptiveAlgorithmsTest`, and JaCoCo payment coverage script).
- **AI Service CI:** Python unit tests (`ai-service`) + deterministic eval gate (`python eval/run_evals.py --mode ci` — [k3-eval-report.md](eval/reports/k3-eval-report.md): `44/44` exact accuracy, `1.0` no-spoiler, `108/108` reading-level checks, `2.674ms` in-process p95, `16/20` held-out zero-LLM = `0.80`, `22/22` red-team with `0` false positives).
- **Frontend CI:** `node --test` unit tests (`strokeAnalysis.test.js`) + Vite `npm run build`.
- **Container & E2E CI:** `docker compose config --quiet` + full-stack `docker compose up -d --build --wait` checking `/actuator/health` (`UP`), AI `/health` (`telemetryStore: "redis"`), frontend `:3000`, Playwright mocked UI suite, and Playwright real full-stack E2E suite (no mocked APIs).
- **Security CI:** Gitleaks secret scanning.

---

## Remaining Launch Items (Honest Status as of `e0c0c51`)

| # | Launch Item | Status at `e0c0c51` | Notes / Next Step |
| :--- | :--- | :--- | :--- |
| 1 | **`#41` Billing / Family Plan Decision** | **Pending** | Defaults to `FAMILY_FREE_PILOT` (`$0`). Final pricing, live processor (Stripe/Razorpay), test-mode checkout, cancellation, and refund policy still open. |
| 2 | **Live Render Redis + Neon Ops** | **Pending Ops** | Provision Render Redis (`REDIS_URL` so `/health` reports `telemetryStore: "redis"`), populate `GEMINI_API_KEYS`, verify Neon credentials and Flyway history (`V25` / upcoming `V26`), set external 5-min uptime monitor on `/health`, and run `ops/post_deploy_smoke.py`. |
| 3 | **Real STT & Phonics Audio** | **Planned** | Reading Coach currently relies on browser Web Speech API (`SpeechRecognition` / `speechSynthesis`); child-tuned STT and recorded phoneme audio clips are not yet built. |
| 4 | **Full Handwriting & Paper Photo ML** | **Planned** | Writing Studio currently uses client-side `b`/`d`/`p`/`q` stroke heuristics and local-only paper preview (never uploaded). Full `a`–`z`/`0`–`9` recognition and opt-in paper grading remain future work. |
| 5 | **Expanded K–3 Curriculum** | **Planned** | `V23` + `V24` currently seed 66 items across 22 banded skills (44 arithmetic + 22 reading/writing). Deepen item bank (target `200+`) and add multi-sentence decodable stories (`V26`+). |
| 6 | **Live LLM Evaluation** | **Planned** | Deterministic CI passes with zero LLM calls. Add and run an opt-in live Gemini evaluation harness to measure hallucination rate, Tier-1 latency, and real token cost per child. |
| 7 | **VPC, Legal Sign-Off & Self-Service Rights** | **Drafted — Review Needed** | Drafts created in [COPPA_PRIVACY_POLICY.md](Documentation/legal/COPPA_PRIVACY_POLICY.md) and [TERMS_OF_SERVICE.md](Documentation/legal/TERMS_OF_SERVICE.md). Require outside counsel review, Verifiable Parental Consent (VPC) flow before paid/public launch, and self-service JSON export + permanent hard-delete endpoints (currently archive-only via `DELETE /api/parent/children/{childId}`). |
| 8 | **Parent-Gate Exit** | **Pending** | Exiting `/slate` back to `/parent` does not yet prompt for parent password verification on `main @ e0c0c51`. |
| 9 | **10–20 Family Pilot** | **Ready for Ops Prep** | Execute using [PILOT_RUNBOOK.md](Documentation/ops/PILOT_RUNBOOK.md); track cohort retention, 10-min daily completion, $\Delta\theta$/hr, digest comprehension, and child AI spend via `/api/admin/pilot/summary`. |
