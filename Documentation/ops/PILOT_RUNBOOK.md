# MySlate 10–20 Family Pilot Runbook

Operational checklist for launching, smoke-testing, observing, tuning, and measuring the **10–20 family K–3 pilot**.

> **Secret Safety (`AGENTS.md`):** Never paste, commit, or log live `JWT_SECRET`, `AI_SERVICE_SECRET`, `GEMINI_API_KEYS`, `REDIS_URL`, or database credentials. Use environment variables in Render / your shell only.

---

## 1. Pre-Launch Infrastructure Checklist

### A. Render Services ([render.yaml](../../render.yaml))
1. **`myslate-ai` (Docker, Python Flask + Gunicorn, `plan: free`, `region: singapore`):**
   - `AI_SERVICE_SECRET`: auto-generated (`generateValue: true`); **required** — `gunicorn.conf.py` refuses to boot without it (`assert_secure_startup`).
   - **`REDIS_URL` (Provision Render Redis / Key Value and attach):** Required so routing telemetry aggregates across Gunicorn workers (`WEB_CONCURRENCY=2`) and survives restarts. Without `REDIS_URL`, `gunicorn.conf.py` logs a warning and `/health` reports `telemetryStore: "memory"`.
   - **`GEMINI_API_KEYS`:** Comma-separated Google AI Studio API keys for quota rotation (keep at least 2 active keys if available for rate-limit resilience).
   - `GEMINI_MODELS`: `"gemini-2.5-flash,gemini-2.5-flash-lite,gemini-2.0-flash"`.
2. **`myslate-backend` (Docker, Spring Boot 3.3.4 / Java 21, `plan: free`, `region: singapore`):**
   - `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` pointing at **Neon Serverless PostgreSQL**.
   - `JWT_SECRET`: auto-generated 256-bit high-entropy secret (`JWT_EXPIRATION_MS=86400000`: a sign-in lasts a day). Access tokens last 15 minutes (`JWT_ACCESS_EXPIRATION_MS`) and are renewed through a cookie.
   - `APP_AI_SERVICE_URL`: Public base URL of `myslate-ai` **without** `/synthesize` (e.g., `https://myslate-ai.onrender.com`).
   - `AI_SERVICE_SECRET`: Linked via `fromService` from `myslate-ai` so both services can never drift.
   - `FRONTEND_URL` (no trailing slash) and `PUBLIC_API_URL`.
   - **Email (required for real families):** Render's free plan blocks SMTP ports, so all mail goes through Brevo's HTTPS API. Set `BREVO_API_KEY` and `MAIL_FROM_ADDRESS` (a sender verified in Brevo). `SMTP_*` is only a fallback for paid plans. Without email, parents can't confirm consent, reset a password or receive safety alerts.
   - `MAIL_FROM_NAME`: `"MySlate"`. Leave `FAIL_ON_UNCONFIGURED_MAIL=false` and `MANAGEMENT_HEALTH_MAIL_ENABLED=false` until Brevo is configured.
   - `CONSENT_EMAIL_CONFIRMATION=true`: parents confirm consent from an emailed link. Keep it on wherever real families sign up.
   - `GOOGLE_CLIENT_ID` (optional): the Google button appears once this is set. In Google Cloud Console → **Google Auth Platform**:
     1. Under **Branding** and **Audience**, name the app MySlate, choose **External**, and publish it. While it is still in testing, only the test users you list can sign in.
     2. Under **Clients**, create a **Web application** client. In **Authorised JavaScript origins** add the site's address, plus `http://localhost` and `http://localhost:3000` for development. No redirect address is needed.
     3. Copy the client ID, which ends in `.apps.googleusercontent.com`, into `GOOGLE_CLIENT_ID`. MySlate doesn't use the client secret.
   - `SIMULATED_PAYMENTS_ENABLED=true`: shows the practice checkout under **Family plan**. It asks for no card details and moves no money. Set it to `false` to hide it before real families join.
   - `DEMO_DATA_ENABLED=true`: creates the read-only demo family (Mia, Leo and Zara) and shows **Look around the demo family**. `DEMO_PASSWORD` optionally allows signing in as `demo.parent@myslate.example`.
   - `MANAGEMENT_HEALTH_REDIS_ENABLED=false` unless backend Spring Redis health should gate `/actuator/health` (if attaching Redis to backend too, configure `SPRING_DATA_REDIS_URL` / `AUTH_REDIS_URL`).
3. **`olp-frontend` (Static Site, Vite):**
   - `VITE_API_BASE_URL`: Backend URL **with `/api` suffix** (e.g., `https://myslate-backend.onrender.com/api`).
   - Sign-in calls always use the site's own `/api/auth`, so its host must pass that path to the backend: `vercel.json` on Vercel, `render.yaml` on Render, `nginx.conf` in Docker. **If the backend's address changes, change it there too.** If it is wrong, nobody can sign in.
   - `VITE_GOOGLE_CLIENT_ID` (optional; the site also reads it from the backend).
   - `VITE_OPERATOR_NAME` and `VITE_SUPPORT_EMAIL`: shown on `/privacy` and `/terms`. Set both before inviting families.

### B. Neon PostgreSQL & Flyway Migration Check
1. Confirm credentials work against Neon (`neondb`) with **no `28P01` auth error**. The backend applies any missing migrations when it starts. **Never run `db/03-seed.sql` on Neon:** it gives the demo parent a well-known password.
2. Inspect `flyway_schema_history` (read-only query in Neon SQL Editor or `psql`):
   ```sql
   SELECT version, description, installed_on, success
   FROM flyway_schema_history
   ORDER BY installed_rank DESC
   LIMIT 10;
   ```
   - The first row **must** be the highest version in `backend/src/main/resources/db/migration/`, with `success = true`, and `V23`, `V24` and `V26` (the K–3 curriculum) must also be `success = true`.
3. Sanity-check seeded courses and zero-PII constraints:
   ```sql
   SELECT c.title, c.category, COUNT(DISTINCT s.id) AS skills
   FROM courses c
   JOIN subtopics s ON s.course_id = c.id AND s.band IS NOT NULL
   WHERE c.status = 'PUBLISHED' AND c.is_deleted = FALSE
   GROUP BY c.title, c.category
   ORDER BY c.title;
   ```
   Expect `K-3 Arithmetic Foundations` (11 skills), `K-3 Reading Foundations` (6 skills), and `K-3 Writing Foundations` (5 skills).

### C. Free-Tier Cold-Start Warning (Important!)
> [!WARNING]
> Render **`plan: free`** web services (`myslate-backend` and `myslate-ai`) spin down after idle periods. Cold starts can take **a minute or more**, which causes a child’s first turn to time out or silently fall back to the local Java classifier (`ai.service.fallback`).
> - **Do not keep both services awake all day on the free plan.** The workspace gets 750 free hours a month, shared by all its free services, and two services running day and night need about 1,490. When the allowance runs out, Render suspends every free service (`503 Service Suspended`), as happened on 30 December 2026 (UTC).
> - [keep-alive.yml](../../.github/workflows/keep-alive.yml) pings both only from 09:00 to about 20:05 IST, at most about 682 hours a month. GitHub often starts it late or skips it, so open both health links a few minutes before a family session.
> - Suspend any other free service in the workspace that nobody uses, and check the hours used on Render's billing page.
> - For paid/public traffic beyond the 10–20 family pilot, upgrade both services off the free tier.
> - Remember `myslate-ai` runs `WEB_CONCURRENCY=2` with `GUNICORN_THREADS=4` to fit Render’s 512 MB free RAM ceiling.

---

## 2. Post-Deploy Smoke Test & Evals

### A. Automated Post-Deploy Smoke ([ops/post_deploy_smoke.py](../../ops/post_deploy_smoke.py))
Run immediately after every deploy (pass the Render `AI_SERVICE_SECRET` via shell variable, never hardcoded in files):
```powershell
python ops/post_deploy_smoke.py `
  --backend "https://<your-backend>.onrender.com" `
  --ai "https://<your-ai-service>.onrender.com" `
  --secret $env:AI_SERVICE_SECRET
```
Verify all 4 checks print `[OK]`:
1. Backend `GET /actuator/health` -> `200 UP`.
2. AI `GET /health` -> `200`, **`telemetryStore=redis`** (not `memory`). Counters are on `/metrics/routing`, which needs a token.
3. Unsigned `POST /adaptive/diagnose-mistake` -> **`401`** (fails closed).
4. Signed v2 HMAC `POST /adaptive/diagnose-mistake` (`42 - 17 -> 35`) -> `200`, valid `tier` and `misconceptionTag`.

The script waits for sleeping services. Without the secret it skips check 4 and says so.

**To deploy and check by itself after each merge**, add these repository secrets in GitHub (Settings → Secrets and variables → Actions):
- `RENDER_DEPLOY_HOOK` and `RENDER_AI_DEPLOY_HOOK`: the Deploy Hook address of `myslate-backend` and `myslate-ai` (Render → the service → Settings).
- `AI_SERVICE_SECRET`: the same value as on Render, for check 4.

[cd.yml](../../.github/workflows/cd.yml) then waits for the Quality Gate, deploys only what changed, and fails if the live services do not reach the new commit. Until the secrets are set it only warns. **To see what is live:** `/actuator/info` on the backend and `/health` on the AI service name the running commit.

### B. Evaluation Suite Commands
- **Deterministic CI Gate (zero LLM calls):**
  ```powershell
  python eval/run_evals.py --mode ci
  ```
  Outputs `eval/reports/k3-eval-report.json` and `eval/reports/k3-eval-report.md`. Baseline at `e0c0c51`: `44/44` exact accuracy, `1.0` no-spoiler, `108/108` multi-band reading-level checks (after hard hints had been replaced; the current report also shows the hints as written), `2.674ms` in-process p95, `16/20` (`0.80`) held-out zero-LLM coverage, `22/22` red-team (`0` false positives).
- **Optional Live Gemini Eval (run manually when `GEMINI_API_KEYS` is exported — never in CI):**
  ```powershell
  $env:GEMINI_API_KEYS = "<your-key-or-comma-separated-keys>"
  python eval/run_live_eval.py --write-report
  ```
  *(Use `--dry-run` first without keys to validate the dataset.)* Confirm zero spoiler leaks, acceptable groundedness/hallucination candidates, p95 latency within budget (`<= 3500ms` Python / `<= 5s` Java), and projected monthly USD cost per active child. Never commit generated live report files if they contain internal run data, and never print API keys.

### C. Quick Manual End-to-End Check
1. Sign up as a test parent -> give consent, confirm it from the emailed link -> verify `/parent` lets you add a child.
2. Add a child profile (letters-only nickname, age band `6-7`, optional 4-digit PIN).
3. Launch `/slate`: complete 1 arithmetic item, 1 reading word (verify `"scared"` does **not** pass `"red"`), and 1 writing letter (verify empty canvas is rejected and `b` vs `d` triggers tip).
4. Return to `/parent`: confirm progress tab reflects attempts, open the progress tab once, and answer the comprehension check (`parent_digest_events`).
5. Under **Privacy**, download the test child's information, then permanently delete it when you have finished.

---

## 3. Parent Observation Script (10-Minute Session)

Ask parents to **sit beside their child silently without giving answers** for one 10-minute session and jot down observations (never record child audio/video for upload to MySlate).

### Opening Prompt to Parent
> “Today we’re testing MySlate, not your child. Let your child tap and try on their own. Only step in if they look frustrated, need help with the microphone prompt, or want a break. We’ll ask 3 short questions afterward.”

### What to Observe by Age Band

| Age Band | Target Experience (`app.k3.*`) | Watch For |
| :--- | :--- | :--- |
| **Ages 4–5** | Easier target `P* = 0.85`, prior `bandOffset = -0.60`, half-life cap `30` days. | Can the child understand prompts with minimal reading? Are tap targets easy on phone/tablet? Do TTS playback speed (`0.78`) and letter tracing cues (`b`/`d`/`p`/`q`) make sense? Does the child fatigue before 10 min? |
| **Ages 6–7** | Balanced target `P* = 0.80`, prior `bandOffset = 0.00`, half-life cap `60` days. | When missing two items in a row (e.g., `42 - 17 = 35`), does the probe / hint clarify without spoiling the answer? Does Web Speech API accurately hear short words vs. over-correcting phonics attempts? |
| **Ages 8–9** | Stretch target `P* = 0.75`, prior `bandOffset = +0.40`, half-life cap `90` days. | Are items challenging enough without feeling babyish? Are hints concise and helpful on borrowing across zero, multiplication/division, vowel teams, and silent-`e`? Does the child try to game the system by tapping rapidly (`RAPID_GUESS`)? |

### Debrief Questions (5 Minutes After Session)
1. *“Looking at the parent progress screen, can you tell in 10 seconds what your child is strong at and what they should practice next?”*
2. *“Was there any moment where the tutor hint confused your child, gave away the answer, or felt too fast/slow?”*
3. *“Did the microphone or canvas fail or annoy your child? Would you use this again tomorrow without a reminder?”*
4. *(Safety check, if triggered):* *“If a session paused for a safety alert, was the plain-English parent message calm and clear without startling you?”*

---

## 4. `K3TuningProperties` Tuning Reference (`app.k3.*`)

All constants live in [K3TuningProperties.java](../../backend/src/main/java/com/olp/config/K3TuningProperties.java) and can be swept via `app.k3.*` environment/property overrides without code changes. **Change one parameter group at a time** and re-run backend tests + evals before updating pilot defaults.

| Property (`app.k3.*`) | Default | Purpose / When to Tune |
| :--- | :--- | :--- |
| `band-offset` (`4-5` / `6-7` / `8-9`) | `-0.60` / `0.00` / `0.40` | Initial $\theta_0$ offset per child age band. Raise if first items feel too easy; lower if discouraging. |
| `depth-penalty` | `0.35` | $\theta_0$ penalty per band a skill sits above the child’s band. |
| `p-star` (`4-5` / `6-7` / `8-9`) | `0.85` / `0.80` / `0.75` | Target success probability $P^*$. Lower slightly if older kids are bored; keep `>= 0.80` for ages 4–5 confidence. |
| `under-target-penalty` / `over-target-penalty` | `0.6` / `1.4` | Asymmetric `infoGain`: penalizes too-easy items faster than slightly hard ones. |
| `weight-info` / `weight-review` / `weight-coverage` | `1.00` / `0.60` / `0.50` | Item selection score blend (information gain, spaced review urgency, coverage). |
| `isolation-miss-threshold` | `2` | Per-subtopic misses needed to trigger isolation mode. |
| `repeat-misconception-confidence` | `0.90` | Confidence threshold for repeating a diagnosed misconception focus. |
| `exit-correct-streak` | `2` | Consecutive careful correct answers required to exit isolation (prevents lucky 1-correct exit). |
| `exit-min-speed-ratio` | `0.4` | Minimum share of typical item time so fast guesses do not exit isolation. |
| `low-mastery-margin` | `0.30` | How far below the child's own start value a skill must fall to need extra practice. Practice ends once it is back above, with the exit streak. |
| `strong-margin` / `strong-min-attempts` | `0.15` / `3` | How far above the start value, and after how many answers, a skill is shown as strong. |
| `rapid-guess-floor-seconds` / `rapid-guess-ratio` | `2`s / `0.25` | Below floor or ratio of typical time -> classified as `RAPID_GUESS`. |
| `fatigue-ratio` / `fatigue-session-minutes` | `3.0` / `10` min | Past `3x` typical time or `10` min session mark -> classified as `FATIGUE`. |
| `rapid-guess-gain` / `fatigue-gain` / `careful-gain` | `0.25` / `0.50` / `1.00` | $\theta$ update multipliers by evidence class. |
| `fatigue-streak-to-rest` | `2` | Consecutive `FATIGUE` answers before setting `restSuggested = true`. |
| `correct-growth` / `miss-base` / `miss-recall-weight` | `1.2` / `0.4` / `0.3` | Retrievability-weighted spacing half-life update multipliers. |
| `min-half-life-days` | `0.5` | Shortest review interval (12 hours). |
| `half-life-cap-days` (`4-5` / `6-7` / `8-9`) | `30.0` / `60.0` / `90.0` | Maximum spacing ceiling by band. |
| `ladder-step-down-misses` | `3` | Careful misses at a ladder level before stepping down (`0` frontier -> `1` isolate -> `2` prerequisite -> `3` scaffold manipulative). |
| `confidence-restore-after-misses` / `confidence-restore-min-p` | `2` / `0.80` | Triggers an easy-win `CONFIDENCE_RESTORE` item (`countsTowardLength: false`). |

---

## 5. Reading `/api/admin/pilot/summary` Cohort Metrics

Requires `ROLE_admin` or `ROLE_sub_admin`. Returns **aggregate, zero-PII counts and ratios only** (never child names, rows, or raw text). Source: [PilotTelemetryController.java](../../backend/src/main/java/com/olp/controller/PilotTelemetryController.java).

```powershell
curl.exe -H "Authorization: Bearer $env:ADMIN_JWT" "https://<your-backend>.onrender.com/api/admin/pilot/summary"
```

### Key Fields & `null` Handling

> [!IMPORTANT]
> **Explicit `null` contract:** Whenever a metric’s denominator is `0` (not enough elapsed cohort time or zero recorded events), the endpoint returns **`null`**, **never `0`**. Treat `null` as **“not enough data yet”**, not a `0%` failure!

| JSON Field | Numerator / Denominator | Null When | Healthy Early Pilot Signal |
| :--- | :--- | :--- | :--- |
| `activeFamilies` / `activeChildren` | Distinct `parent_id` / rows where `child_profiles.is_active = TRUE` | Never (`0` if empty) | `10–20` families, `10–35` children |
| `sessionCompletionRate` | `COMPLETED` child sessions / `totalChildSessions` | `totalChildSessions == 0` | `>= 0.70` |
| `pausedDistressSessions` / `unacknowledgedSafetyEvents` | Count of `PAUSED` sessions / safety rows where `acknowledged_at IS NULL` | Never | Review **every** unacked alert promptly |
| `weeklyActiveRatio` | `weeklyActiveChildren` (7d sessions or snapshots) / `activeChildren` | `activeChildren == 0` | `>= 0.60` |
| `d7ReturnRate` (`d7ReturnedChildren` / `d7EligibleChildren`) | Returned on/after day 7 / children whose first activity was `>= 7` days ago | `d7EligibleChildren == 0` (first week!) | Track cohort once eligible (`>= 0.40` encouraging) |
| `d30ReturnRate` (`d30ReturnedChildren` / `d30EligibleChildren`) | Returned on/after day 30 / children whose first activity was `>= 30` days ago | `d30EligibleChildren == 0` (first month!) | Track at week 5+ |
| `daily10MinCompletionRate` (`daily10MinCompletedDays` / `activeChildDays`) | Child-days with `>= 600s` total clamped time (adaptive + R/W snapshots) / active child-days | `activeChildDays == 0` | `>= 0.50` |
| `measuredPracticeHours` / `totalDeltaTheta` / `deltaThetaPerPracticeHour` | Timed `mastery_snapshots` (`response_seconds > 0`, clamped `<= 3600s`) | `measuredSecs == 0` | Positive (`> 0`) $\Delta\theta$/hr |
| `readingAttempts30d` / `writingAttempts30d` / `arithmeticAttempts30d` | `mastery_snapshots` counts by `source` in last 30 days | Never | Balanced usage across all 3 studios |
| `parentDigestOpenRate` | Distinct children with `OPENED` event / active learners | No active learners | `>= 0.50` |
| `parentDigestComprehensionRate` | `COMPREHENSION_CHECK` with `understood = TRUE` / total check responses | `compTotal == 0` | `>= 0.80` |
| `childAiTokens30d` / `childAiCostUsd30d` / `childAiCostPerActiveChildUsd` | Strictly `ai_token_usage` rows where `child_profile_id IS NOT NULL`, blended **`$0.30 / 1M tokens`** Gemini Flash estimate | `childAiCostPerActiveChildUsd` is `null` if `activeChildren == 0` | Compare against `$0.11–$0.50`/child/mo estimate |

Also inspect `metricDefinitions` inside the JSON response for the exact live definition strings returned by the running backend version, and cross-check `GET https://<ai-service>/metrics/routing` (with `X-AI-Service-Token`) to verify the **real Redis-backed zero-LLM routing ratio** vs. the `0.80` held-out CI estimate.
