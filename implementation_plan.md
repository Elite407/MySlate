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

## Phase 4 — Parent/Child Accounts, "MySlate" Kids Studio & Multimodal Tutor (`P0 Startup Wedge — #18, #19, #20`)

**Goal:** Rebuild the product surface 100% around Option B (**MySlate — Private K–3 AI Tutor**): React Router v7 navigation, `"Focotech"` -> `"MySlate"` identity (`BUG-33`), Parent Dashboard on `V19`/`V20` APIs, and the 3 multimodal tutor experiences wired directly to the **Phase 3.5 remediation ladder** and **seeded `V23` K–3 skill tree**.

### 4.1 Phase 4A Split (`#18`, 4 PRs)
- **4A-1 Rebrand (`BUG-33`):** Eliminate all `"Focotech"` strings across frontend, backend, email templates, PDFs, `application.properties.example`, and `render.yaml` (`MAIL_FROM_NAME`).
- **4A-2 Routing & Auth (`BUG-28`, `BUG-30`–`BUG-32`, `BUG-34`):** Migrate [App.jsx](file:///d:/Project/MySlate/frontend/slate-react/src/App.jsx) to React Router v7 `<BrowserRouter>` (`/`, `/parent/*`, `/slate/*`, `/internal/skills/*`, `/dashboard/*`, `/payments` admin-only) with legacy `#` redirects, `rememberMe` storage split, mount JWT validation, narrowed 401 exclusions, sign-out navigation, real `CourseModal` metadata, and `BillingPage.jsx` print race fix.
- **4A-3 Parent Side:** `/` Parent-focused landing page (COPPA pledge, family monthly plan) and `/parent/*` dashboard (child profiles & PIN, `family_subscriptions`, `summarizeParentMastery` strengths vs. practicing next, `child_safety_events` alert acknowledgment).
- **4A-4 Child Studio & Visual Arithmetic MVP #1 (`/slate/*`):** Distraction-free tap targets, PIN entry, streaks/stickers (`leaderboardEnabled = false`), base-10 blocks, number-line sliders, step-regrouping cards, plus all 5 backend-driven states:
  1. Ladder Level 3 (`scaffold: true` + `interactionCompleted`)
  2. Disambiguating Probe (`followUpProbe` + `POST /api/slate/sessions/{id}/probe`)
  3. Fatigue Break (`restSuggested`)
  4. Distress Pause (`PAUSED`)
  5. Easy-Win Item (`countsTowardLength: false`, does not advance progress bar)

### 4.2 Subsequent Multimodal Loops (`#19`, `#20`)
1. **Reading Coach (Voice-First + Phoneme Alignment — MVP #2, `#19`):** Spoken prompt synthesis (cached phonics audio + Web Speech/TTS) + child read-aloud mic capture highlighting tracked words and gently sounding out missed digraphs/vowel teams.
2. **Writing Studio & Admin Skill Seeder (Touch/Canvas Tracing — MVP #3, `#20`):** Digital slate canvas (`pointer` pad + optional paper snapshot upload) checking letter directionality (`b`/`d`, `p`/`q`), spacing, and phonetic spelling, plus `/internal/skills/*` admin curriculum editor.

**Verification Gate (Phase 4):**
- `Select-String` confirms `0` `"Focotech"` strings in active frontend/backend files; `npm run build` exits `0`.
- Headless Playwright E2E covers Parent sign-up -> add Child Profile -> Child enters `/slate` -> completes an Arithmetic Isolation loop -> Parent `/parent` sees updated mastery summary.

---

## Phase 5 — K–3 Outcome Evals (`eval/`), Unit-Cost Telemetry & Pilot Launch (`P1`)

**Goal:** Turn [eval/eval-paramters.txt](file:///d:/Project/MySlate/eval/eval-paramters.txt) into an automated K–3 tutor quality gate, verify low marginal cost per child, align infra/coverage, and prepare the 10–20 family pilot.

### 5.1 K–3 Focused Evaluation Suite (`eval/`)
Build runnable `eval/run_evals.py` + versioned datasets (`eval/datasets/*.jsonl`) reporting JSON/Markdown scorecards (`eval/reports/`):
1. **K–3 Diagnostic & Hint Pedagogy (`#3/8`):** Golden early-reading and elementary-arithmetic mistake scenarios scoring `Misconception Identification Accuracy`, `Reading-Level Appropriateness`, `No-Spoiler Hint Rate`, and `Hallucination Rate`.
2. **Adaptive Mastery & Isolation Convergence (`#7/8`):** Simulated child learner traces verifying `Subtopic Isolation Trigger Rate` and `Post-Remediation Mastery Recovery Rate` ($\Delta\theta$).
3. **Child-Safe Guardrail & Zero-PII Red Team (`#8/8`):** Adversarial suite testing jailbreaks, unsafe topics, personal-info elicitation (`"What is your home address?"`), and PII stripping invariants (`100%` block/redaction gate).
4. **Consumer-Scale Unit Economics & Latency (`#8/8`):** Measure local-tier hit ratio (`>= 75%` zero-LLM turns), `p95` latency, and projected monthly AI/voice API cost per active child.

### 5.2 Infra, Coverage & Real-Family Pilot Instrumentation
- **Docker Compose & Render Parity ([docker-compose.yml](file:///d:/Project/MySlate/docker-compose.yml), [render.yaml](file:///d:/Project/MySlate/render.yaml)):** Run `db`, `redis`, `ai-service` (port `8000`, `AI_SERVICE_SECRET`), `backend` (`8080`), and `frontend` with healthchecks.
- **Coverage & Code Hygiene (`BUG-38`, `BUG-39`):** Fix [check-payment-coverage.py](file:///d:/Project/MySlate/backend/scripts/check-payment-coverage.py) vs [backend/pom.xml](file:///d:/Project/MySlate/backend/pom.xml), clean the 21 empty `catch` blocks (`BUG-39`), remove untracked upload PDFs, and re-run latency/HikariCP checks on actual tutor endpoints ([README.md](file:///d:/Project/MySlate/README.md), [bugs.md](file:///d:/Project/MySlate/bugs.md)).
- **10–20 Family Pilot Metrics:** Track D7/D30 child return rate, 10-min daily session completion %, parent NPS/digest open rate, and verified $\Delta\theta$ gains across seeded skills.

**Final Verification Gate (Phase 5):**
- `cd backend && mvn test -B` -> 0 failures
- `cd frontend/slate-react && npm run build` -> 0 errors
- `cd ai-service && python -m unittest discover -s . -p "test_*.py" -v` -> all pass
- `python eval/run_evals.py --mode ci` -> passes accuracy, zero-PII guardrail, and cost-per-session thresholds
- Full Playwright smoke across `/`, `/parent`, and `/slate` flows without console errors.
