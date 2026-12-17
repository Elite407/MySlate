-- Phase 3.5 Step 2 (V20): a session stopped for the child's wellbeing (e.g. distress language) is neither
-- completed nor abandoned. PAUSED sessions accept no further answers and serve no further questions.
ALTER TABLE adaptive_quiz_sessions DROP CONSTRAINT IF EXISTS chk_adaptive_sessions_status;
ALTER TABLE adaptive_quiz_sessions ADD CONSTRAINT chk_adaptive_sessions_status
    CHECK (status IN ('IN_PROGRESS', 'COMPLETED', 'ABANDONED', 'EXPIRED', 'PAUSED'));
