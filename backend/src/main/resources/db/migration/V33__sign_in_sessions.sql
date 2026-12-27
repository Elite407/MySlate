-- V33: a parent's sign-in, renewed through an HttpOnly cookie instead of a long-lived token in browser storage.
-- Only hashes are stored. Additive and idempotent. Mirrored in db/01-schema.sql.
CREATE TABLE IF NOT EXISTS sign_in_sessions (
    id             UUID        PRIMARY KEY,
    user_id        INTEGER     NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    secret_hash    VARCHAR(64) NOT NULL,
    previous_hash  VARCHAR(64),
    renewed_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at     TIMESTAMPTZ NOT NULL,
    keep_signed_in BOOLEAN     NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_sign_in_sessions_user ON sign_in_sessions(user_id);
