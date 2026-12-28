-- V34: four small corrections. Mirrored in db/01-schema.sql, db/02-indexes.sql and db/03-seed.sql.

-- 1. A reset code is stored as a keyed hash (64 characters), never as the code itself. Codes live ten minutes, so
--    the ones already stored are simply ended and wiped.
ALTER TABLE two_factor_tokens ALTER COLUMN otp_code TYPE VARCHAR(64);
UPDATE two_factor_tokens SET is_used = TRUE, otp_code = '' WHERE LENGTH(otp_code) < 64;

-- 2. While a child practises, this sign-in is locked out of the parent area until the grown-up check.
ALTER TABLE sign_in_sessions ADD COLUMN IF NOT EXISTS parent_locked BOOLEAN NOT NULL DEFAULT FALSE;

-- 3. Both are covered by a unique constraint that starts with the same columns.
DROP INDEX IF EXISTS idx_mastery_child;
DROP INDEX IF EXISTS idx_mastery_student_subtopic;

-- 4. Easy, medium and hard now start at -2, -1 and 0 instead of -0.5, 0 and 0.5, so a new child's target chance of
--    success can be reached. What each question has learned from answers is kept: only its starting point moves.
UPDATE question_stats s
SET elo_difficulty = s.elo_difficulty - CASE UPPER(TRIM(q.difficulty)) WHEN 'EASY' THEN 1.5 WHEN 'HARD' THEN 0.5 ELSE 1.0 END
FROM questions q WHERE q.id = s.question_id;
-- Averages spoiled by one long pause start again.
UPDATE question_stats SET avg_seconds = NULL, response_samples = 0 WHERE avg_seconds > 300;
