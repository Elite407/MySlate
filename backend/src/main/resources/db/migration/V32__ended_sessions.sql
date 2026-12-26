-- V32: sessions ended by signing out or resetting a password, so a restart or a second server still refuses them.
-- Rows are only needed until the sign-in would have expired anyway. Additive and idempotent. Mirrored in db/01-schema.sql.
CREATE TABLE IF NOT EXISTS ended_sessions (
    token_hash VARCHAR(64) PRIMARY KEY,
    expires_at TIMESTAMPTZ NOT NULL
);

-- Every session of this user that started before ended_before is refused.
CREATE TABLE IF NOT EXISTS session_cutoffs (
    user_id      INTEGER     PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    ended_before TIMESTAMPTZ NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL
);
