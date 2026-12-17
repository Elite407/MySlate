-- Phase 3.5 Step 1 (V19): Parent/child identity, zero-PII child learners, family billing,
-- per-skill tutoring state, child-safety events, and leaderboard-off defaults.
--
-- Design: a child is a first-class learner (child_profiles), NOT a users row. Children never get an
-- email, password, phone or birthdate. Tutor state (mastery, adaptive sessions) can belong to either
-- a legacy LMS student (student_id) or a child (child_profile_id) -- exactly one, enforced by CHECK.
--
-- Additive and idempotent. Mirrored into db/01-schema.sql, db/02-indexes.sql and db/03-seed.sql.

-- ---------------------------------------------------------------------------
-- 1. PARENT role (the paying adult). ddl-auto=validate does not check CHECK constraints,
--    so RoleConstraintGuard verifies this list against the code at startup.
-- ---------------------------------------------------------------------------
ALTER TABLE users DROP CONSTRAINT IF EXISTS chk_users_role;
ALTER TABLE users ADD CONSTRAINT chk_users_role
    CHECK (role IN ('student', 'instructor', 'admin', 'sub_admin', 'parent'));

-- ---------------------------------------------------------------------------
-- 2. Child learners -- zero PII by construction.
--    nickname: letters, spaces, hyphens and apostrophes only, so digits (phone numbers, house
--    numbers), '@' (emails) and URLs cannot be stored at all.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS child_profiles (
    id                   SERIAL PRIMARY KEY,
    parent_id            INTEGER     NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    nickname             VARCHAR(24) NOT NULL,
    age_band             VARCHAR(3)  NOT NULL,
    avatar_key           VARCHAR(32) NOT NULL DEFAULT 'owl',
    quick_pin_hash       VARCHAR(100),
    pin_failed_attempts  INTEGER     NOT NULL DEFAULT 0,
    pin_locked_until     TIMESTAMP,
    daily_goal_minutes   INTEGER     NOT NULL DEFAULT 10,
    is_active            BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMP   NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP   NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_child_profiles_age_band CHECK (age_band IN ('4-5', '6-7', '8-9')),
    CONSTRAINT chk_child_profiles_nickname CHECK (nickname ~ '^[[:alpha:]][[:alpha:] ''-]{0,23}$'),
    CONSTRAINT chk_child_profiles_goal     CHECK (daily_goal_minutes BETWEEN 5 AND 60),
    CONSTRAINT chk_child_profiles_pin_fail CHECK (pin_failed_attempts >= 0)
);

-- ---------------------------------------------------------------------------
-- 3. Family subscription (one plan per parent, decoupled from course pricing).
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS family_subscriptions (
    id                       SERIAL PRIMARY KEY,
    parent_id                INTEGER       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    plan_code                VARCHAR(40)   NOT NULL DEFAULT 'FAMILY_MONTHLY',
    status                   VARCHAR(20)   NOT NULL DEFAULT 'TRIALING',
    price_amount             NUMERIC(10,2) NOT NULL,
    currency                 VARCHAR(3)    NOT NULL DEFAULT 'INR',
    provider                 VARCHAR(20)   NOT NULL DEFAULT 'SIMULATED',
    provider_subscription_id VARCHAR(100),
    current_period_start     TIMESTAMP     NOT NULL DEFAULT NOW(),
    current_period_end       TIMESTAMP     NOT NULL,
    cancel_at_period_end     BOOLEAN       NOT NULL DEFAULT FALSE,
    cancelled_at             TIMESTAMP,
    created_at               TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_family_sub_status   CHECK (status IN ('TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_family_sub_provider CHECK (provider IN ('SIMULATED', 'RAZORPAY', 'STRIPE')),
    CONSTRAINT chk_family_sub_price    CHECK (price_amount >= 0),
    CONSTRAINT chk_family_sub_period   CHECK (current_period_end > current_period_start)
);

-- ---------------------------------------------------------------------------
-- 4. Curriculum: developmental band of each skill (drives age-conditioned priors in Step 3).
-- ---------------------------------------------------------------------------
ALTER TABLE subtopics ADD COLUMN IF NOT EXISTS band VARCHAR(3);
ALTER TABLE subtopics DROP CONSTRAINT IF EXISTS chk_subtopics_band;
ALTER TABLE subtopics ADD CONSTRAINT chk_subtopics_band
    CHECK (band IS NULL OR band IN ('4-5', '6-7', '8-9'));

-- ---------------------------------------------------------------------------
-- 5. Per-skill tutoring state, owned by a legacy student OR a child learner.
-- ---------------------------------------------------------------------------
ALTER TABLE student_subtopic_mastery ALTER COLUMN student_id DROP NOT NULL;
ALTER TABLE student_subtopic_mastery
    ADD COLUMN IF NOT EXISTS child_profile_id       INTEGER REFERENCES child_profiles(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS consecutive_misses     INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS consecutive_correct    INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_misconception_tag VARCHAR(80),
    ADD COLUMN IF NOT EXISTS last_response_seconds  INTEGER;
ALTER TABLE student_subtopic_mastery DROP CONSTRAINT IF EXISTS chk_mastery_one_learner;
ALTER TABLE student_subtopic_mastery ADD CONSTRAINT chk_mastery_one_learner
    CHECK (num_nonnulls(student_id, child_profile_id) = 1);
ALTER TABLE student_subtopic_mastery DROP CONSTRAINT IF EXISTS uq_mastery_child_subtopic;
ALTER TABLE student_subtopic_mastery ADD CONSTRAINT uq_mastery_child_subtopic
    UNIQUE (child_profile_id, subtopic_id);

-- ---------------------------------------------------------------------------
-- 6. Adaptive sessions: child-owned sessions do not create LMS quiz_attempts rows, and carry the
--    remediation-ladder state (Step 3.6). `version` backs optimistic locking (Step 3.7).
-- ---------------------------------------------------------------------------
ALTER TABLE adaptive_quiz_sessions ALTER COLUMN attempt_id DROP NOT NULL;
ALTER TABLE adaptive_quiz_sessions ALTER COLUMN student_id DROP NOT NULL;
ALTER TABLE adaptive_quiz_sessions
    ADD COLUMN IF NOT EXISTS child_profile_id     INTEGER REFERENCES child_profiles(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS remediation_level    INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS isolation_miss_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS version              BIGINT  NOT NULL DEFAULT 0;
ALTER TABLE adaptive_quiz_sessions DROP CONSTRAINT IF EXISTS chk_adaptive_sessions_one_learner;
ALTER TABLE adaptive_quiz_sessions ADD CONSTRAINT chk_adaptive_sessions_one_learner
    CHECK (num_nonnulls(student_id, child_profile_id) = 1);
ALTER TABLE adaptive_quiz_sessions DROP CONSTRAINT IF EXISTS chk_adaptive_sessions_remediation_level;
ALTER TABLE adaptive_quiz_sessions ADD CONSTRAINT chk_adaptive_sessions_remediation_level
    CHECK (remediation_level BETWEEN 0 AND 3);

-- ---------------------------------------------------------------------------
-- 7. Per-answer evidence on the served item. Response time was previously stored only as an
--    item-level average, so guess and fatigue detection had nothing to read.
-- ---------------------------------------------------------------------------
ALTER TABLE adaptive_served_questions
    ADD COLUMN IF NOT EXISTS submitted_answer  TEXT,
    ADD COLUMN IF NOT EXISTS outcome_fraction  NUMERIC(5,4),
    ADD COLUMN IF NOT EXISTS response_seconds  INTEGER,
    ADD COLUMN IF NOT EXISTS answered_at       TIMESTAMP;

-- One served item per position in a session. A double-tapped "next" could previously write two
-- rows at the same order_index; renumber only the sessions affected, preserving serve order.
WITH dup_sessions AS (
    SELECT session_id
    FROM adaptive_served_questions
    GROUP BY session_id
    HAVING COUNT(*) <> COUNT(DISTINCT order_index)
),
renumbered AS (
    SELECT q.id, ROW_NUMBER() OVER (PARTITION BY q.session_id ORDER BY q.order_index, q.served_at, q.id) AS new_index
    FROM adaptive_served_questions q
    JOIN dup_sessions d ON d.session_id = q.session_id
)
UPDATE adaptive_served_questions q
SET order_index = r.new_index
FROM renumbered r
WHERE q.id = r.id AND q.order_index <> r.new_index;

-- The same race under-counted questions_served; it can never be lower than the rows that exist.
UPDATE adaptive_quiz_sessions s
SET questions_served = m.max_index
FROM (SELECT session_id, MAX(order_index) AS max_index FROM adaptive_served_questions GROUP BY session_id) m
WHERE s.id = m.session_id AND s.questions_served < m.max_index;

ALTER TABLE adaptive_served_questions DROP CONSTRAINT IF EXISTS uq_adaptive_served_session_order;
ALTER TABLE adaptive_served_questions ADD CONSTRAINT uq_adaptive_served_session_order
    UNIQUE (session_id, order_index);

-- ---------------------------------------------------------------------------
-- 8. Child-safety events for the parent dashboard (Step 2.1). Stores the category only --
--    never the child's raw text.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS child_safety_events (
    id               SERIAL PRIMARY KEY,
    child_profile_id INTEGER     NOT NULL REFERENCES child_profiles(id) ON DELETE CASCADE,
    session_id       INTEGER     REFERENCES adaptive_quiz_sessions(id) ON DELETE SET NULL,
    category         VARCHAR(30) NOT NULL,
    source           VARCHAR(30) NOT NULL DEFAULT 'TUTOR_INPUT',
    created_at       TIMESTAMP   NOT NULL DEFAULT NOW(),
    acknowledged_at  TIMESTAMP,
    acknowledged_by  INTEGER     REFERENCES users(id) ON DELETE SET NULL,
    CONSTRAINT chk_child_safety_category CHECK (category IN ('CHILD_DISTRESS', 'UNSAFE_CONTENT', 'PERSONAL_INFO', 'PROMPT_INJECTION')),
    CONSTRAINT chk_child_safety_source   CHECK (source IN ('TUTOR_INPUT', 'VOICE_INPUT', 'WRITING_INPUT'))
);

-- ---------------------------------------------------------------------------
-- 9. Peer leaderboards are off for children: new course rules default off, and the platform
--    kill switch (read with a "false" fallback) is recorded explicitly so admins can see it.
-- ---------------------------------------------------------------------------
ALTER TABLE course_gamification_rules ALTER COLUMN leaderboard_enabled SET DEFAULT FALSE;

INSERT INTO platform_settings (setting_key, setting_value, category, description)
VALUES ('gamification.leaderboard_enabled', 'false', 'PLATFORM',
        'Peer leaderboards. Off for child learners (COPPA); per-course toggles cannot override it.')
ON CONFLICT (setting_key) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 10. Indexes
-- ---------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_child_profiles_parent_active
    ON child_profiles(parent_id) WHERE is_active;
CREATE UNIQUE INDEX IF NOT EXISTS uq_family_sub_one_live_per_parent
    ON family_subscriptions(parent_id) WHERE status IN ('TRIALING', 'ACTIVE', 'PAST_DUE');
CREATE INDEX IF NOT EXISTS idx_mastery_child
    ON student_subtopic_mastery(child_profile_id) WHERE child_profile_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_adaptive_sessions_child
    ON adaptive_quiz_sessions(child_profile_id, course_id, status) WHERE child_profile_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_child_safety_open
    ON child_safety_events(child_profile_id, created_at DESC) WHERE acknowledged_at IS NULL;
