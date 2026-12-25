# MySlate — K–3 Private AI Tutor

**MySlate** is a 1-on-1 private AI tutor helping young children (ages 4–9) master **reading, writing, and arithmetic** through adaptive IRT/ELO knowledge tracing, 3-stage misconception diagnostics, and child-safe scaffolding.

> [!NOTE]
> The prior adult MOOC / enterprise LMS v1 codebase is preserved on Git tag `archive/lms-v1-snapshot` (`87f5024`). Active product development on `pranamya` follows the Option B startup roadmap in [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md) and [yc-privatter-k3-tutor-strategy.md](file:///d:/Project/MySlate/Documentation/plans/yc-privatter-k3-tutor-strategy.md).

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.3.4, Spring Security, Spring Data JPA (`ddl-auto=validate`), Flyway (`V1`–`V18`), JJWT 0.12.5
- **AI Microservice:** Python 3, Flask, Pydantic, `google-genai` (`GEMINI_MODELS` fallback chain), deterministic-first K–3 misconception diagnostics & COPPA/child-safe guardrails
- **Frontend:** React 19, Vite, Tailwind CSS, Lucide Icons, Axios ([`frontend/slate-react`](file:///d:/Project/MySlate/frontend/slate-react))
- **Database & Cache:** PostgreSQL (Neon Serverless PostgreSQL / local Docker Compose), Redis, Caffeine
- **Containerization:** Docker & Docker Compose

---

## Core Architecture & Modules

### 1. Adaptive Mastery & 3-Stage Diagnostic Engine (`backend/`)
- **IRT/ELO Knowledge Tracing:** [MasteryService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/MasteryService.java) tracks per-skill ability ($\theta$), item difficulty ($\beta$), weighted `QuestionSubtopic` updates, and spaced-repetition `halfLifeDays`.
- **Diagnostic Subtopic Isolation:** [AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java) diagnoses mistakes (`/adaptive/diagnose-mistake`), activates **Subtopic Isolation Mode** on consecutive misses or low $\theta$, and emits plain-English Strengths vs. Focus Gaps summaries.
- **Guardrails & Orchestration:** [AiGuardrailService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AiGuardrailService.java) and [LlmOrchestrationService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/LlmOrchestrationService.java) enforce `X-AI-Service-Token` HMAC auth, COPPA zero-PII scrubbing, prompt-injection defense, and age-4–9 no-spoiler hint checks.

### 2. Python AI Microservice (`ai-service/`)
- **Tiered Inference (~80% Zero-LLM Target):** [k3_diagnostics.py](file:///d:/Project/MySlate/ai-service/k3_diagnostics.py) resolves K–3 arithmetic (regrouping/borrowing, carry, operation confusion, place value, off-by-one) and early reading/writing (`b`/`d` & `p`/`q` reversals, silent-`e`, digraphs, short vowels) deterministically with an in-memory LRU cache before falling back to Gemini for novel errors.
- **Child-Safe Guardrails:** [guardrails.py](file:///d:/Project/MySlate/ai-service/guardrails.py) enforces HMAC authentication, zero-PII redaction, delimiter escaping, external URL removal, and reading-level bounds.

---

## Project Structure

```text
├── backend/                       # Spring Boot 3 REST API & Flyway migrations (V1..V18)
├── ai-service/                    # Python Flask AI & K-3 misconception diagnostic service
├── frontend/slate-react/          # React 19 + Vite frontend
├── db/                            # Authoritative PostgreSQL schema, indexes, and seed SQL
├── eval/                          # K-3 tutor evaluation harness & parameters
├── benchmarks/                    # k6 & HikariCP load/latency benchmarking scripts & reports
├── design/                        # Warm Radiant EdTech UI design system & prototypes
├── Documentation/                 # Active architecture, strategy, and verification reports
├── implementation_plan.md         # Phased Option B startup implementation plan
├── FR-IMPLEMENTATION-ROADMAP.md   # Module disposition & FR baseline mapping
└── docker-compose.yml             # Local PostgreSQL + Redis containers
```

---

## Getting Started

### 1. Local Database & Redis
```bash
docker compose up -d
```
Runs PostgreSQL (`localhost:5432/online_learning`, `postgres` / `postgres`) initialized from `db/01-schema.sql`, `db/02-indexes.sql`, and `db/03-seed.sql`, plus Redis on `127.0.0.1:6379`.

### 2. Run & Verify Backend
```bash
cd backend
mvn test -B
mvn spring-boot:run
```
API listens on `http://localhost:8080`.

### 3. Run & Verify Python AI Service
```bash
cd ai-service
pip install -r requirements.txt
python -m unittest discover -s . -p "test_*.py" -v
python app.py
```
AI service listens on `http://localhost:8000` (configure `GEMINI_API_KEYS`, `GEMINI_MODELS`, and `AI_SERVICE_SECRET` via `.env`).

### 4. Run & Build Frontend
```bash
cd frontend/slate-react
npm install
npm run build
npm run dev
```
Vite dev server runs on `http://localhost:3000`.

### 5. Try It with the Demo Family
Start the backend with `DEMO_DATA_ENABLED=true`, then choose **Look around the demo family** on the sign-in page. It has three children with practice history and can't be changed.

- **Without Docker:** point `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` at Neon. The backend applies missing migrations when it starts. Never run `db/03-seed.sql` on Neon: it deletes users and courses.
- **Without email:** set `CONSENT_EMAIL_CONFIRMATION=false` for local development only. To read the emails MySlate would send, such as password reset codes, set `LOCAL_MAIL_DIR` to a folder and each one is saved there as a web page.
- **Email, Google sign-in and deployment settings:** see [the pilot runbook](Documentation/ops/PILOT_RUNBOOK.md).
- **Windows, "Unable to establish loopback connection":** set `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=<repo>/backend/target`.
