-- Phase 3.3: 3-Stage Misconception Diagnosis & Subtopic Isolation Schema (Option B K-3 Tutor)

ALTER TABLE adaptive_quiz_sessions
    ADD COLUMN IF NOT EXISTS remediation_mode     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS isolated_concept     VARCHAR(120),
    ADD COLUMN IF NOT EXISTS isolated_subtopic_id INTEGER REFERENCES subtopics(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS consecutive_misses   INTEGER NOT NULL DEFAULT 0;

ALTER TABLE adaptive_served_questions
    ADD COLUMN IF NOT EXISTS misconception_tag    VARCHAR(80),
    ADD COLUMN IF NOT EXISTS diagnosed_reason     TEXT,
    ADD COLUMN IF NOT EXISTS isolated_concept     VARCHAR(120),
    ADD COLUMN IF NOT EXISTS remediation_mode     BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS gentle_hint          TEXT;

CREATE INDEX IF NOT EXISTS idx_adaptive_served_misconception
    ON adaptive_served_questions(session_id, misconception_tag);
