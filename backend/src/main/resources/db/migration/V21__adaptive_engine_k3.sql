-- Phase 3.5 Step 3 (V21): state the K-3 adaptive engine needs beyond V19.
--
-- Additive and idempotent. Mirrored into db/01-schema.sql.

-- ---------------------------------------------------------------------------
-- 1. Response-time samples. avg_seconds was a running mean divided by times_served, so every
--    answer without a timing dragged the mean toward zero. Existing averages were computed over
--    times_served answers, which is the best available sample count for them.
-- ---------------------------------------------------------------------------
ALTER TABLE question_stats
    ADD COLUMN IF NOT EXISTS response_samples INTEGER NOT NULL DEFAULT 0;
UPDATE question_stats
SET response_samples = times_served
WHERE avg_seconds IS NOT NULL AND response_samples = 0;
ALTER TABLE question_stats DROP CONSTRAINT IF EXISTS chk_question_stats_samples;
ALTER TABLE question_stats ADD CONSTRAINT chk_question_stats_samples
    CHECK (response_samples >= 0 AND response_samples <= times_served);

-- ---------------------------------------------------------------------------
-- 2. Remediation ladder root (Step 3.6). isolated_subtopic_id is the skill being drilled right now;
--    at level 2 that is the prerequisite, so the ladder needs to remember the skill it climbs back to.
-- ---------------------------------------------------------------------------
ALTER TABLE adaptive_quiz_sessions
    ADD COLUMN IF NOT EXISTS ladder_root_subtopic_id INTEGER REFERENCES subtopics(id) ON DELETE SET NULL;

-- ---------------------------------------------------------------------------
-- 3. Per-answer evidence class (Step 3.4): guess / fatigue / careful / scaffold. Two fatigued
--    answers in a row end the session warmly, which needs the previous answer's class.
-- ---------------------------------------------------------------------------
ALTER TABLE adaptive_served_questions
    ADD COLUMN IF NOT EXISTS attempt_evidence VARCHAR(20);
ALTER TABLE adaptive_served_questions DROP CONSTRAINT IF EXISTS chk_adaptive_served_evidence;
ALTER TABLE adaptive_served_questions ADD CONSTRAINT chk_adaptive_served_evidence
    CHECK (attempt_evidence IS NULL OR attempt_evidence IN ('RAPID_GUESS', 'FATIGUE', 'CAREFUL', 'SCAFFOLD'));
