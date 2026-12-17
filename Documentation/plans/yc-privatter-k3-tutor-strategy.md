# YC "The Privatter" Strategy — MySlate Option B Startup Spin-Off

**Decision Status:** **LOCKED TO OPTION B (2026-12-15)** — Reposition **MySlate** exclusively as a consumer-scale **1-on-1 Private AI Tutor for young children (ages 4–9)** teaching **reading, writing, and arithmetic** (aligned with Y Combinator Fall 2026 RFS #1: *"The Privatter"*).

Active execution roadmap: [implementation_plan.md](file:///d:/Project/MySlate/implementation_plan.md).
Enterprise LMS preservation rule: Tag commit `87f5024` (post-Phase 2 & Render deploy merge) as `archive/lms-v1-snapshot` before deprecating MOOC marketplace/proctoring screens from the startup build.

---

## 1. Why Option B Only

Bolting a `"Kids"` course tab onto a multi-vendor MOOC + instructor-payout + proctoring LMS dilutes both product ergonomics and startup narrative. Repositioning **MySlate** directly around the **Parent-Buyer / Child-Learner** tutor wedge matches both:
- **Brand fit:** *"MySlate"* naturally evokes a child's physical learning slate.
- **Technical fit:** The hardest algorithmic core—knowledge tracing, adaptive item selection, misconception diagnostics, guardrails, and evals—is already built in Spring Boot + Python `ai-service`.

---

## 2. Architecture Transition: LMS -> Private K–3 Tutor

| Dimension | Legacy MOOC Surface (`archive/lms-v1-snapshot`) | MySlate Option B Startup Product |
| :--- | :--- | :--- |
| **Target Learner** | Teens, college students, self-paced adults | Ages 4–9 (early reading, handwriting, elementary arithmetic) |
| **Account & Buyer Model** | Learner self-registers; instructors apply & onboard bank payouts | **Parent (`PARENT`) owns account & family subscription; Child uses zero-PII `child_profiles` avatar/PIN** |
| **Primary Modality** | YouTube lectures, PDF notes, typed RAG chat, proctored MCQ exams | **Voice-first read-aloud, touch/stylus drawing slate, interactive arithmetic manipulatives** |
| **Core Tutoring Engine** | [MasteryService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/MasteryService.java) + [AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java) + [adaptive_ai.py](file:///d:/Project/MySlate/ai-service/adaptive_ai.py) | Kept & upgraded with **Diagnostic Subtopic Isolation** (`ai-service/guardrails.py` + `/adaptive/diagnose-mistake`) |
| **Gamification** | Points, streaks, badges, **public peer leaderboards** | Daily streaks & private sticker badges **only** (`leaderboardEnabled = false` globally) |
| **Monetization** | Marketplace per-course pricing, coupons, instructor revenue split | **Single consumer family monthly subscription** (`PaymentSubscriptionService`) |
| **Surfaces Hidden / Sunset** | Course marketplace storefront, instructor payouts/KYC, promo coupons, webcam/screen-share exam monitoring | Archived on `archive/lms-v1-snapshot`; excluded from `/`, `/parent`, and `/slate` UI |

---

## 3. Core Technical Strategy

### A. Keep the Deep Backend IP
1. **IRT/ELO Mastery + Decay ([MasteryService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/MasteryService.java)):** Tracks ability ($\theta$), difficulty ($\beta$), weighted atomic skills (`QuestionSubtopic`), and spaced-repetition `halfLifeDays`—retargeted directly from CS topics to atomic K–3 skills (e.g., *CVC blending*, *silent-e*, *2-digit subtraction with regrouping*, *letter reversal `b`/`d`*).
2. **Frontier + Isolation Loop ([AdaptiveQuizService.java](file:///d:/Project/MySlate/backend/src/main/java/com/olp/service/AdaptiveQuizService.java)):** Holds items near $P^* = 0.70$, enters **Subtopic Isolation Mode** after consecutive errors, diagnoses the exact misconception, and produces plain-English strengths/focus summaries for parents.
3. **Evaluation Harness (`eval/` + [eval-paramters.txt](file:///d:/Project/MySlate/eval/eval-paramters.txt)):** Scores K–3 hint pedagogy, zero-PII child safety, mastery recovery ($\Delta\theta$), and per-child API unit cost before real-family testing.

### B. Sequencing the Multimodal Wedge (Don't Build Everything at Once)
1. **First Beachhead (Phase 3 + 4 MVP):** **Visual Arithmetic Tutor** (base-10 blocks + number line + step regrouping diagnosis) paired with **Parent Mastery Dashboard** & **zero-PII Child Studio**.
2. **Second Loop:** **Voice-First Reading Coach** (microphone read-aloud tracking + phoneme/syllable hints).
3. **Third Loop:** **Writing Slate Canvas** (stroke directionality, `b`/`d` reversal checks, phonetic spelling feedback).

### C. Consumer-Scale Unit Economics & Child Safety (Non-Negotiable)
- **Tiered Inference (~80% Zero-LLM Target):** Deterministic drills, phonics audio sprites, and `MasteryService` scheduling execute locally at negligible cost; invoke multimodal/LLM APIs only on novel mistakes or custom hints so gross margin works at a consumer family price point.
- **COPPA / GDPR-K Strict Boundary:** Never put child names, emails, or locations inside LLM prompts/logs; enforce child reading-level + off-topic refusal + no-spoiler hint guardrails in `ai-service/guardrails.py`.

---

## 4. Pre-YC Traction Milestones
- Ship MVP to **10–20 real families (ages 5–8)** with weekly observation sessions.
- Instrument four metrics in telemetry + `eval/`:
  1. D7 / D30 child return rate & 10-minute session completion %
  2. Verified $\Delta\theta$ mastery gain per hour of slate practice
  3. Parent comprehension/retention of weekly mastery digests
  4. Marginal AI + voice cost per active child per month
