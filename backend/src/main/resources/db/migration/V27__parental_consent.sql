-- V27: record of each parent's consent before any child profile is created.
-- Only a hash of the emailed confirmation token is stored. Additive and idempotent.
-- Mirrored in db/01-schema.sql and db/02-indexes.sql.
CREATE TABLE IF NOT EXISTS parental_consents (
    id               SERIAL PRIMARY KEY,
    parent_id        INTEGER     NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    policy_version   VARCHAR(20) NOT NULL,
    method           VARCHAR(20) NOT NULL,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    token_hash       VARCHAR(64),
    token_expires_at TIMESTAMP,
    requested_at     TIMESTAMP   NOT NULL DEFAULT NOW(),
    granted_at       TIMESTAMP,
    withdrawn_at     TIMESTAMP,
    CONSTRAINT chk_parental_consents_method CHECK (method IN ('EMAIL_CONFIRMED', 'IN_APP')),
    CONSTRAINT chk_parental_consents_status CHECK (status IN ('PENDING', 'GRANTED', 'WITHDRAWN'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_parental_consents_open
    ON parental_consents(parent_id, policy_version) WHERE status IN ('PENDING', 'GRANTED');
CREATE UNIQUE INDEX IF NOT EXISTS uq_parental_consents_token
    ON parental_consents(token_hash) WHERE token_hash IS NOT NULL;
