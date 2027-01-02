# MySlate — K–3 Private AI Tutor

**MySlate** is a 1-on-1 private AI tutor built for young children (**ages 4–9**) and their parents. It teaches **maths, reading, and writing** using adaptive knowledge tracing, deterministic-first misconception diagnosis, hands-on visual manipulatives, and strict child-safety guardrails — with **no ads, no leaderboards, and no external links** inside the child's learning studio.

> **Try it live:** [myslate-iota.vercel.app](https://myslate-iota.vercel.app) — click **Look around the demo family** on the landing or sign-in page (no account required).

> [!NOTE]
> MySlate is strictly for children aged 4 to 9 and their parents. It started as an adult course platform; that surface was removed in PR #57 and remains preserved in Git history at commit [`87f5024`](https://github.com/Elite407/MySlate/tree/87f50246faec711b0ea97ca7d2925f25fb80190d).

---

## Why MySlate?

Young learners do not just need a right/wrong score or a generic chatbot. When a 6-year-old answers `42 - 17 = 35`, two different mistakes can be behind it: taking the smaller digit from the larger one, or borrowing a ten and forgetting to take it away. MySlate asks one short follow-up question that tells them apart. It catches **why** a child missed a question, isolates that exact skill, and steps down gently until it clicks:

- **Parent-first, child-safe split:** Parents manage consent, privacy, daily goals, safety alerts, and plans behind a parent gate; children enter a calm, large-tap-target studio (`Pip` mascot, stickers, streaks, no open chat or web links).
- **Deterministic-first AI economics:** Most K–3 mistakes (regrouping/borrowing, carry errors, place value, `b`/`d` & `p`/`q` reversals, short vowels, silent-`e`, digraphs) are diagnosed locally via rule tables and an LRU cache (~80% zero-LLM target) before calling Gemini for novel errors.
- **Concrete before abstract:** When hints aren't enough, the remediation ladder swaps in interactive manipulatives (base-10 blocks, number-line slider, regrouping cards, phonics voice coach, and letter-tracing canvas).
- **Built for real K–3 mastery:** Tracks per-skill ability (`theta`), difficulty (`beta`), response latency, and spaced-repetition recall half-life (`halfLifeDays`), surfacing plain-English **Strong vs. Practising Next** summaries to parents.

---

## Live Services

| Component | Live URL | Hosting | Notes |
| --- | --- | --- | --- |
| **Web App (Frontend)** | [myslate-iota.vercel.app](https://myslate-iota.vercel.app) | Vercel (Vite SPA) | Connected to `Elite407/MySlate` (`main`, root `frontend/slate-react`) |
| **REST API (Backend)** | [myslate-backend.onrender.com](https://myslate-backend.onrender.com/actuator/health) | Render (Docker, Singapore) | Spring Boot 3.3, Flyway migrations, `ddl-auto=validate` |
| **AI Diagnostic Service** | [myslate-ai.onrender.com](https://myslate-ai.onrender.com/health) | Render (Docker, Singapore) | Flask + Gunicorn (2 workers), Redis telemetry |
| **Database** | Neon Serverless PostgreSQL 16 | Neon (`myslate` / `neondb`, Singapore) | Direct unpooled JDBC connection for Flyway |
| **Telemetry Store** | Render Key Value (`myslate-redis`) | Render (Singapore) | Shared routing counters across AI workers |

> [!TIP]
> On Render's Free plan, services sleep after 15 minutes of inactivity. [`.github/workflows/keep-alive.yml`](.github/workflows/keep-alive.yml) is scheduled to ping both health endpoints every 10 minutes from **09:00 to ~20:05 IST**, but GitHub starts scheduled jobs late or skips them, so the services are often asleep. **The first visit can take a minute or two.** At night they are meant to sleep, to stay under Render's 750 free hours a month. Every free service in the workspace shares those hours, including ones from other projects. If the free allowance runs out, Render suspends them all, and the health links above answer `503 Service Suspended`.

---

## System Architecture

```mermaid
flowchart LR
    U["Parent / Child Browser"] --> FE["Vercel: myslate-frontend (React 19 + Vite)"]
    FE -->|"HTTPS REST + JWT"| BE["Render: myslate-backend (Spring Boot 3.3 / Java 21)"]
    FE -->|"OAuth Popup"| GIS["Google Identity Services"]

    BE -->|"JDBC + Flyway"| DB[("Neon Postgres 16 (myslate)")]
    BE -->|"X-AI-Service-Token HMAC (5s timeout)"| AI["Render: myslate-ai (Flask + Gunicorn)"]
    BE -->|"HTTPS API"| MAIL["Brevo Email (Consent, Reset, Alerts)"]
    BE -.->|"Verify ID Token"| GIS

    AI -->|"Tier 0 Rules + LRU Cache"| AI
    AI -->|"Tier 1 Novel Errors (3.5s budget)"| GEM["Google Gemini (Model Rotation)"]
    AI -->|"Shared Routing Telemetry"| REDIS[("Render Redis / Valkey")]

    GHA["GitHub Actions (keep-alive.yml)"] -->|"09:00-20:05 IST"| BE
    GHA -->|"09:00-20:05 IST"| AI
```

### Key Architectural Boundaries

- **Backend → AI timeout & graceful fallback:** [`LlmOrchestrationService.java`](backend/src/main/java/com/olp/service/LlmOrchestrationService.java) enforces a **5-second total budget** (`1s` connect + `4s` read), while [`gemini_rotator.py`](ai-service/gemini_rotator.py) caps Gemini calls at `3.5s`. If the AI service is asleep or slow, the backend falls back seamlessly to its local Java classifier ([`K3MisconceptionClassifier.java`](backend/src/main/java/com/olp/service/K3MisconceptionClassifier.java)) and logs the fallback metric.
- **Trust & auth separation:** `myslate-backend` signs AI calls with `X-AI-Service-Token` HMAC using a shared `AI_SERVICE_SECRET`. Parents receive 15-minute `ROLE_parent` JWTs, held only in page memory and renewed through an `HttpOnly`, `SameSite=Strict` cookie; children receive scoped `CHILD_SESSION` tokens (with non-numeric `child:<id>` subjects) that [`JwtAuthenticationFilter`](backend/src/main/java/com/olp/security/JwtAuthenticationFilter.java) restricts exclusively to `/api/slate/**`.
- **Schema governance:** `spring.jpa.hibernate.ddl-auto=validate` is strictly enforced. All schema and seed updates are explicit SQL migrations in `backend/src/main/resources/db/migration/` mirrored in [`db/01-schema.sql`](db/01-schema.sql), [`db/02-indexes.sql`](db/02-indexes.sql), and [`db/03-seed.sql`](db/03-seed.sql).

---

## Adaptive Tutor & Tiered AI Pipeline

```mermaid
flowchart TD
    Q["Select Next Item (Band-Conditioned Target Probability)"] --> A["Child Submits Answer + Response Latency"]
    A --> SAFE{"Child-Safety & PII Guard"}
    SAFE -->|"Distress"| PAUSE["Pause Session Calmly + Alert Parent"]
    SAFE -->|"PII / Prompt Injection"| REDACT["Scrub PII & Log Safety Event"]
    SAFE -->|"Safe"| EVAL{"Correct?"}
    REDACT --> EVAL

    EVAL -->|"Yes"| UPD["IRT/ELO Update (theta, halfLifeDays) + Streaks"]
    EVAL -->|"No"| DIAG["Tier 0: Rule Table + LRU Cache (~80% Zero-LLM)"]
    DIAG -->|"Matched"| HINT["Age-Band No-Spoiler Hint (4-5 / 6-7 / 8-9)"]
    DIAG -->|"Novel / Unclassified"| GEM["Tier 1: Gemini Fallback (3.5s Cap)"]
    GEM --> OUT["Output Guard: Reading Level + No-Spoiler Check"]
    HINT --> OUT

    OUT --> LAD["Remediation Ladder"]
    LAD --> L1["Level 1: Isolate Subtopic (On Repeated Misses)"]
    LAD --> L2["Level 2: Step Down to Prerequisite Skill"]
    LAD --> L3["Level 3: Hands-On Manipulative Scaffold"]
    L1 --> UPD
    L2 --> UPD
    L3 --> UPD
    UPD -->|"Confidence Restore / Goal Met"| END["Easy-Win Wrap-Up or Calm Rest Suggestion"]
    UPD --> PAR["Parent Dashboard: Strong vs. Practising Next"]
```

- **IRT/ELO Knowledge Tracing:** [`MasteryService.java`](backend/src/main/java/com/olp/service/MasteryService.java) updates per-skill `theta`, weighted `QuestionSubtopic` mastery, latency classification, and spaced-repetition `halfLifeDays`.
- **Remediation Ladder & Isolation:** [`AdaptiveQuizService.java`](backend/src/main/java/com/olp/service/AdaptiveQuizService.java) walks struggling learners from Frontier (`0`) → Subtopic Isolation (`1`) → Prerequisite Step-Down (`2`) → Concrete Manipulative Scaffold (`3`), exits isolation only on a mastery-gated streak with hysteresis, and supports follow-up probes plus `CONFIDENCE_RESTORE` items that do not advance the progress bar.
- **K–3 Diagnostic Engine:** [`k3_diagnostics.py`](ai-service/k3_diagnostics.py) and [`k3_rules.py`](ai-service/k3_rules.py) share parity-tested misconception rules with Java (`K3MisconceptionClassifier.java`) and aggregate routing counts across workers in Redis (`myslate:ai:routing_telemetry`).

---

## App Surfaces & Routes

| Route | Audience | Key Features & Modules |
| --- | --- | --- |
| `/` | Public | Sunny Sky Studio landing page, how it helps, privacy/cost overview, one-click demo family |
| `/signin`, `/signup`, `/verify-email` | Parents | Email/password auth, Google Sign-In, password reset by email, OTP modal |
| `/consent/confirm`, `/weekly-note/stop`, `/privacy`, `/terms` | Parents / Public | Emailed parental consent confirmation, stopping the weekly email, COPPA privacy policy, terms of service |
| `/parent/*` | Parents (`ROLE_parent`) | Child profiles & PINs, **Strong vs. Practising Next** mastery summary, safety alert acknowledgement, [`ConsentPanel`](frontend/slate-react/src/components/parent/ConsentPanel.jsx), [`PrivacyPanel`](frontend/slate-react/src/components/parent/PrivacyPanel.jsx) (export/delete), [`PlanPanel`](frontend/slate-react/src/components/parent/PlanPanel.jsx) (simulated checkout & receipts), [`ParentGateModal`](frontend/slate-react/src/components/parent/ParentGateModal.jsx) |
| `/slate/*` | Children (`CHILD_SESSION`) | Maths Studio ([`SlateStudio`](frontend/slate-react/src/components/slate/SlateStudio.jsx)): [`BaseTenBlocks`](frontend/slate-react/src/components/slate/BaseTenBlocks.jsx), [`NumberLineSlider`](frontend/slate-react/src/components/slate/NumberLineSlider.jsx), [`RegroupingCard`](frontend/slate-react/src/components/slate/RegroupingCard.jsx), streaks & stickers |
| `/slate/reading` | Children (`CHILD_SESSION`) | [`ReadingCoach`](frontend/slate-react/src/components/slate/ReadingCoach.jsx): phonics prompts, read-aloud speech, whole-word checks |
| `/slate/writing` | Children (`CHILD_SESSION`) | [`WritingStudio`](frontend/slate-react/src/components/slate/WritingStudio.jsx): letter-tracing canvas, [`strokeAnalysis.js`](frontend/slate-react/src/components/slate/strokeAnalysis.js) (`b`/`d`/`p`/`q` reversal checks) |
| `/internal/skills/*` | Staff (`admin`, `sub_admin`) | Internal K–3 skill & question management (`InternalSkillsPage`) |

---

## Security, Privacy & Child Safety

- **COPPA-aligned consent & data controls:** Emailed parental consent is required before adding a child (`CONSENT_EMAIL_CONFIRMATION=true`). Parents can export or delete family data from `/parent/*`.
- **Zero-PII & prompt-injection defense:** Both [`AiGuardrailService.java`](backend/src/main/java/com/olp/service/AiGuardrailService.java) and [`guardrails.py`](ai-service/guardrails.py) scrub PII, escape delimiters, strip external URLs, and validate age-band reading levels (`4-5`, `6-7`, `8-9`) and no-spoiler hint rules.
- **Distress & safety escalation:** Distress signals pause the session calmly (`STATUS_PAUSED`) and fire parent alert events delivered via Brevo HTTPS email.
- **Simulated payments flag:** Family plan checkout (`SIMULATED_PAYMENTS_ENABLED=true`) is a clearly labelled simulation — no card numbers are requested and no money moves. Set to `false` before onboarding paying families.
- **Secret scanning:** Gitleaks runs on every PR and push in CI. Never commit `backend/src/main/resources/application.properties` or `.env*` files.

---

## Tech Stack

- **Frontend:** React 19, Vite 8, React Router 7, Tailwind CSS 3, Axios, Lucide Icons (`frontend/slate-react/`)
- **Backend:** Java 21, Spring Boot 3.3.4, Spring Security, Spring Data JPA (`ddl-auto=validate`), Flyway, JJWT 0.12.5, Brevo HTTPS client
- **AI Microservice:** Python 3, Flask, Gunicorn, `google-genai` (`GEMINI_MODELS` rotation), Redis telemetry
- **Data & Cache:** PostgreSQL 16 (Neon / Docker Compose), Redis / Valkey
- **Testing & Evals:** JUnit / Maven + PostgreSQL integration tests, Python `unittest`, `eval/run_evals.py` CI gate, Node unit tests, Playwright (mocked + full-stack)
- **CI/CD & Ops:** GitHub Actions, Docker & Docker Compose, Vercel, Render

---

## Project Structure

```text
├── backend/                       # Spring Boot 3 REST API, adaptive engine & Flyway migrations
├── ai-service/                    # Python Flask K-3 diagnostics, guardrails & Gemini rotation
├── frontend/slate-react/          # React 19 + Vite SPA (Landing, Parent Portal, Child Studios)
├── db/                            # Authoritative PostgreSQL schema, indexes & local seed SQL
├── eval/                          # K-3 evaluation harness, datasets & CI/live reports
├── ops/                           # Post-deploy smoke verification script
├── Documentation/                 # Database architecture, strategy, runbook & legal docs
├── design/                        # Visual design references
├── .github/workflows/             # CI quality gate, CD & daytime Render keep-alive
├── render.yaml                    # Render Blueprint for backend, AI service & static site
├── docker-compose.yml             # Whole app in containers: PostgreSQL, Redis, AI service, backend, site
└── implementation_plan.md         # Master Option B roadmap
```

---

## Getting Started (Local Development)

### 1. Local Database & Redis
```bash
docker compose up -d db redis
```
Starts PostgreSQL (`localhost:5432/online_learning`, `postgres` / `postgres`) and Redis (`127.0.0.1:6379`).

To run the whole app in containers instead, use `docker compose up -d --build`, open `http://localhost:3000` and skip steps 2–4. The demo family is already switched on.

### 2. Backend (`backend/`)
```bash
cd backend
mvn test -B
mvn spring-boot:run
```
API listens on `http://localhost:8080`.

### 3. Python AI Service (`ai-service/`)
```bash
cd ai-service
pip install -r requirements.txt
python -m unittest discover -s . -p "test_*.py" -v
python app.py
```
AI service listens on `http://localhost:8000` (configure `GEMINI_API_KEYS`, `GEMINI_MODELS`, `AI_SERVICE_SECRET`, and optional `REDIS_URL` via `.env`).

### 4. Frontend (`frontend/slate-react/`)
```bash
cd frontend/slate-react
npm install
npm test
npm run build
npm run dev
```
Vite dev server listens on `http://localhost:3000`.

### 5. Explore with the Demo Family
Start the backend with `DEMO_DATA_ENABLED=true`, then click **Look around the demo family** on the landing or sign-in page. It loads a read-only family (`demo.parent@myslate.example`, rebuilt on startup) with three children and two weeks of practice history:

| Child | Age Band | Avatar | Daily Goal |
| --- | --- | --- | --- |
| **Leo** | `4–5` | `dino` | 10 min/day |
| **Mia** | `6–7` | `owl` | 10 min/day |
| **Zara** | `8–9` | `fox` | 15 min/day |

### Local Tips
- **Without Docker:** Point `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` at Neon. Flyway runs missing migrations on startup. **Never** run `db/03-seed.sql` on Neon (it inserts a well-known dev password).
- **Without email:** Set `CONSENT_EMAIL_CONFIRMATION=false` locally only. Set `LOCAL_MAIL_DIR` to a folder to capture outgoing emails (such as password-reset codes) as HTML files.
- **Windows (`Unable to establish loopback connection`):** Set `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=<repo>/backend/target`.

---

## Testing, Evals & CI/CD

| Suite | Command |
| --- | --- |
| Backend unit & Postgres integration tests | `cd backend && mvn test -B` |
| Python AI unit & rule-parity tests | `cd ai-service && python -m unittest discover -s . -p "test_*.py" -v` |
| K–3 deterministic eval suite (CI gate) | `python eval/run_evals.py --mode ci` |
| Frontend unit tests & production build | `cd frontend/slate-react && npm test && npm run build` |
| Playwright E2E (mocked UI) | `cd frontend/slate-react && npm run test:e2e` |
| Playwright E2E (full-stack) | `cd frontend/slate-react && npm run test:e2e:fullstack` |
| Post-deploy smoke script | `python ops/post_deploy_smoke.py --backend <backend URL> --ai <AI service URL> --secret <AI_SERVICE_SECRET>` |

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs these checks on every push and pull request: **Path Detection** (skips checks a change cannot affect), **Gitleaks Secret Scan**, **Frontend Typecheck & Vite Build**, **Backend PostgreSQL & Maven Tests**, **AI Service Python Unit & Parity Tests**, **Docker Build Check**, **Playwright E2E (Mocked & Full-Stack)**, and **CI Quality Gate**.

---

## Documentation Index

- **Operations & Deployment:** [Documentation/ops/PILOT_RUNBOOK.md](Documentation/ops/PILOT_RUNBOOK.md)
- **Database Architecture:** [Documentation/architecture/database-architecture.md](Documentation/architecture/database-architecture.md)
- **Product Strategy (Option B):** [Documentation/plans/yc-privatter-k3-tutor-strategy.md](Documentation/plans/yc-privatter-k3-tutor-strategy.md)
- **Privacy Policy (COPPA):** [Documentation/legal/COPPA_PRIVACY_POLICY.md](Documentation/legal/COPPA_PRIVACY_POLICY.md)
- **Terms of Service:** [Documentation/legal/TERMS_OF_SERVICE.md](Documentation/legal/TERMS_OF_SERVICE.md)
- **Security Policy:** [SECURITY.md](SECURITY.md) · **Contributing:** [CONTRIBUTING.md](CONTRIBUTING.md)
