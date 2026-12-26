# MySlate Privacy Policy (COPPA & GDPR-K Draft)

> **[LEGAL REVIEW REQUIRED]**
> This document is an engineering-accurate draft prepared for the **MySlate** K–3 Private AI Tutor pilot (policy version `2026-12-25`). The plain-language version parents see is published at `/privacy`; keep the two in step. It is **not** legal advice. Before launching publicly or charging families, qualified privacy counsel must review and finalize:
> 1. Legal entity name, registered address, privacy contact email, and Data Protection Officer (if applicable).
> 2. **Verifiable Parental Consent (VPC)** mechanism under COPPA (e.g., credit-card micro-transaction/authorization, signed consent form, or approved VPC vendor). **Implemented today:** "email-plus" consent (an in-app agreement confirmed from a link emailed to the parent, `parental_consents`, `V27`). Counsel must confirm this method is sufficient for how MySlate uses and discloses children's information.
> 3. Applicable state/regional notices (e.g., CCPA/CPRA, GDPR-K Art. 8 digital age of consent by EU Member State, India DPDP Act 2023 verifiable parental consent).
> 4. Third-party processor Data Processing Agreements (DPAs), including hosting, database, email, and LLM providers.
> 5. Exact data retention periods and backup purge SLAs.

**Effective Date:** `[PENDING COUNSEL SIGN-OFF]`
**Operator:** `[LEGAL ENTITY NAME — PENDING]`
**Contact:** `[PRIVACY EMAIL — PENDING]`

---

## 1. Plain-English Summary for Parents

MySlate is a private, 1-on-1 reading, writing, and arithmetic tutor built for children ages **4–9**. Parents and legal guardians own the account. Children never create accounts, never enter an email or phone number, and never see ads or public leaderboards.

**What we do:**
- Give your child a zero-PII profile: letters-only **nickname**, **age band** (`4-5`, `6-7`, or `8-9`), **avatar**, optional **hashed 4-digit PIN**, **daily goal minutes** (`5–60`), and **hint language** (English, Hindi or Gujarati).
- Track skill progress (`theta`, attempts, accuracy, and spaced-repetition intervals) so the tutor can adjust difficulty and show you strengths and focus areas.
- Screen typed/transcribed inputs for distress, unsafe words, personal information, and prompt-injection attempts. If triggered, we log **only the alert category and source** — never the child’s raw words — and alert you in `/parent`.

**What we do NOT do:**
- **No child emails, phone numbers, real full names, addresses, or birthdates.**
- **No ads, no ad trackers, no selling or sharing child data for advertising.**
- **No public profiles, peer chat, or leaderboards** (platform setting `gamification.leaderboard_enabled = false`).
- **No raw voice audio stored on MySlate servers.**
- **No handwriting images uploaded or stored on MySlate servers.**

---

## 2. Information We Collect

### A. Parent / Guardian Account (Adults 18+)
When a parent creates an account, we collect:
- Name, email address, and BCrypt-hashed password (or Google OAuth identity token if you choose Google Sign-In).
- Email verification status and account status.
- Optional phone number if you use phone/OTP flows.
- Subscription plan metadata (`family_subscriptions`: plan code, status, billing period, provider reference). During the early pilot, accounts default to the free `FAMILY_FREE_PILOT` tier with no payment card collected. *(Paid family billing details are `[PENDING #41]`.)*
- Parent digest interaction events (`parent_digest_events`: whether you opened a child’s progress summary or answered the plain-English comprehension check).

### B. Child Learner Profile (Zero-PII by Construction)
Enforced in both backend validation (`ChildProfileService`) and database `CHECK` constraints (`V19`):
- **Nickname:** 1–24 letters (spaces, hyphens, and apostrophes only — numbers, emails, and links are rejected).
- **Age band:** `4-5`, `6-7`, or `8-9` (never a birthdate).
- **Avatar key:** One of 8 cartoon icons (`owl`, `fox`, `panda`, `rocket`, `star`, `turtle`, `whale`, `dino`).
- **Optional 4-digit PIN:** Stored only as a BCrypt hash (prevents siblings from switching profiles; locks for 5 minutes after 5 failed attempts).
- **Daily goal:** Integer from `5` to `60` minutes (default `10`).

A child profile is **never** a login user record and receives only a short-lived child session token (`90` minutes default TTL, configurable `5–240` min) scoped strictly to `/api/slate/**`.

### C. Learning Progress & Diagnostics
- Adaptive session records, served question IDs, correctness, response timing (`response_seconds`, clamped `0–3600s`), misconception tags (e.g., `SILENT_E_OMISSION`, `SUBTRACTION_BORROW_ACROSS_ZERO`), and remediation ladder level.
- Skill mastery history (`mastery_snapshots`: `theta_before`, `theta_after`, `delta_theta`, `source`, `response_seconds`, timestamp) used to compute parent progress summaries and aggregate pilot metrics.
- Aggregate AI token counts (`ai_token_usage.child_profile_id`) to monitor unit cost per active child without storing prompt content.

### D. Child Safety Alerts (Category Only)
When the tutor’s guardrail catches a safety concern (`CHILD_DISTRESS`, `UNSAFE_CONTENT`, `PERSONAL_INFO`, or `PROMPT_INJECTION`), MySlate saves **only**:
- Child profile reference, optional session reference, **category**, **source** (`TUTOR_INPUT`, `VOICE_INPUT`, or `WRITING_INPUT`), and timestamps (including when the parent acknowledged the alert).
- **We never persist or log the child’s raw words or spoken text inside `child_safety_events`.** If `CHILD_DISTRESS` is detected, the session immediately pauses (`PAUSED`) and displays a warm message encouraging the child to talk to a trusted grown-up.

---

## 3. Voice & Handwriting Canvas

### Reading Coach (Voice)
- **No raw audio is uploaded to or stored on MySlate servers.**
- When a child taps the microphone, MySlate uses the **browser’s built-in Web Speech API** (`SpeechRecognition` / `webkitSpeechRecognition`) to turn speech into text on the client device, then sends only the short recognized text string to `/api/slate/reading/check` for whole-word matching and guardrail screening.
- **Important disclosure for parents (`[LEGAL REVIEW REQUIRED]`):** Depending on your browser and device (for example, Google Chrome or Safari), the browser vendor’s own speech-recognition service may process microphone audio under that vendor’s privacy terms. Parents who prefer not to use browser speech recognition can always **type the word** instead.

### Writing Studio (Canvas)
- When a child traces letters on the screen, stroke coordinates are analyzed **in the browser** (`strokeAnalysis.js`) to compute a minimal summary (e.g., `forward`, `reversed`, or `unclear`). **Canvas stroke images are not uploaded or stored on MySlate servers.**

---

## 4. How We Use Information & AI Processing

- **Adaptive tutoring:** Most K–3 turns are handled deterministically on our servers (zero external LLM call). When an error is novel and requires a Tier-1 AI hint, our backend strips PII and target answers, signs the request with HMAC-SHA256 (`X-AI-Service-Token`), and sends only the anonymized prompt context (`age_band`, question context, scrubbed mistake) to our `ai-service`, which may call **Google Gemini** (`GEMINI_API_KEYS`).
- **Reading-level & spoiler guards:** Outputs are validated before display to enforce age-band reading levels, strip external URLs, and avoid leaking final answers.
- **Parent progress & safety:** Showing strengths, focus areas, and safety category alerts in `/parent`.
- **Aggregate pilot analytics:** An internal admin endpoint (`/api/admin/pilot/summary`) reports **cohort-level counts and ratios only** (no child names, rows, or text).
- **No model training claims (`[LEGAL REVIEW REQUIRED]`):** Confirm exact Google Gemini API paid-tier vs. free-tier data-retention / training terms before launch.

---

## 5. Subprocessors & Service Providers

| Category | Provider / Role | Data Shared |
| :--- | :--- | :--- |
| Application Hosting | Render (or configured container host) | Backend, AI service, frontend static site |
| Database | Neon Serverless PostgreSQL | Encrypted parent accounts, zero-PII child profiles, mastery history, category-only safety alerts |
| Caching / Telemetry | Redis (when configured via `REDIS_URL`) | Aggregate routing counters & rate-limit state |
| AI Hint Generation | Google Gemini API (Tier-1 fallback only) | De-identified, PII-scrubbed learning context |
| Email Delivery | Brevo (HTTPS API) | Parent account emails (verification, password reset, consent confirmation, category-only safety alerts). If the parent opts in, a weekly note with the child’s nickname and practice summary; off by default, with a stop link in every note |
| Browser Speech Recognition | User’s browser/OS vendor (only if child taps mic) | Audio handled by browser Web Speech API |

*Final subprocessor list, regions, and DPA links: `[LEGAL REVIEW REQUIRED]`.*

---

## 6. Children’s Privacy Rights (Parent Controls)

Under COPPA and GDPR-K, parents and legal guardians have the right to:
1. **Review** their child’s profile, learning progress, and open safety alerts inside `/parent`.
2. **Stop collection / Archive a profile** at any time from `/parent` (`DELETE /api/parent/children/{childId}`), which immediately deactivates the profile (`is_active = FALSE`) and stops active learning sessions.
3. **Download a copy (JSON export)** of everything held about a child (`GET /api/parent/privacy/children/{childId}/export`).
4. **Permanently delete** one child’s profile and associated records (`POST /api/parent/privacy/children/{childId}/delete`).
5. **Withdraw consent**, which permanently deletes every child on the account (`POST /api/parent/privacy/withdraw-consent`), or **delete the whole account** (`POST /api/parent/privacy/delete-account`).

> **Current implementation note:**
> All of these are self-service in `/parent` under **Privacy**. Deletion is immediate in the live database; copies in database backups remain until those backups expire (`[LEGAL REVIEW REQUIRED]`: confirm the backup window with the database provider). No child profile can be created, and no child session opened, without recorded consent to the current policy version.

---

## 7. Security & Retention

- Passwords and optional 4-digit child PINs are stored only as BCrypt hashes.
- Internal backend-to-AI communication uses fail-closed v2 HMAC-SHA256 tokens bound to timestamp, nonce, HTTP method, path, and SHA-256 body hash.
- Parents stay signed in through one strictly necessary cookie that scripts cannot read. It lasts up to a day and is not used for tracking.
- Child JWTs are short-lived and scoped strictly to `/api/slate/**`; child sessions cannot access parent billing, profile management, or admin endpoints.
- **Retention schedule (`[LEGAL REVIEW REQUIRED]`):** Confirm exact retention windows for archived child profiles, `mastery_snapshots`, `child_safety_events`, `ai_token_usage`, server logs, and database backups.

---

## 8. Changes & Contact

If we make material changes to how we collect or use children’s information, we will notify parents via the email address on file and obtain renewed consent where required by law.

Questions, privacy requests, or safety concerns: **`[PRIVACY EMAIL — PENDING]`**
