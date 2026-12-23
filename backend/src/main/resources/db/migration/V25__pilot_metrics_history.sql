-- Option B (#40): Additive pilot telemetry schema for true cohort retention,
-- theta gain per practice hour, reading/writing activity, parent digest opens,
-- and child-attributed AI token usage.
--
-- Mirrored in db/01-schema.sql and db/02-indexes.sql.

ALTER TABLE ai_token_usage
    ADD COLUMN IF NOT EXISTS child_profile_id INTEGER REFERENCES child_profiles(id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS mastery_snapshots (
    id               BIGSERIAL PRIMARY KEY,
    child_profile_id INTEGER      NOT NULL REFERENCES child_profiles(id) ON DELETE CASCADE,
    subtopic_id      INTEGER      NOT NULL REFERENCES subtopics(id) ON DELETE CASCADE,
    course_id        INTEGER      REFERENCES courses(id) ON DELETE SET NULL,
    theta_before     NUMERIC(6,3) NOT NULL,
    theta_after      NUMERIC(6,3) NOT NULL,
    delta_theta      NUMERIC(6,3) NOT NULL,
    source           VARCHAR(40)  NOT NULL DEFAULT 'PRACTICE',
    response_seconds INTEGER,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS parent_digest_events (
    id               BIGSERIAL PRIMARY KEY,
    parent_id        INTEGER     NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    child_profile_id INTEGER     NOT NULL REFERENCES child_profiles(id) ON DELETE CASCADE,
    event_type       VARCHAR(30) NOT NULL,
    understood       BOOLEAN,
    created_at       TIMESTAMP   NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_parent_digest_event_type CHECK (event_type IN ('OPENED', 'COMPREHENSION_CHECK'))
);

CREATE INDEX IF NOT EXISTS idx_ai_token_usage_child_created
    ON ai_token_usage(child_profile_id, created_at DESC)
    WHERE child_profile_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_mastery_snapshots_child_created
    ON mastery_snapshots(child_profile_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_parent_digest_events_child_created
    ON parent_digest_events(child_profile_id, created_at DESC);
