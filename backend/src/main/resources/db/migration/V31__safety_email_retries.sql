-- V31: whether the parent has been emailed about a safety alert, so a failed email is tried again.
-- Alerts from before this stay NULL and are never emailed. Additive and idempotent. Mirrored in db/01-schema.sql.
ALTER TABLE child_safety_events ADD COLUMN IF NOT EXISTS email_status VARCHAR(10);
ALTER TABLE child_safety_events ADD COLUMN IF NOT EXISTS email_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE child_safety_events ADD COLUMN IF NOT EXISTS email_next_at TIMESTAMP;
ALTER TABLE child_safety_events DROP CONSTRAINT IF EXISTS chk_child_safety_email_status;
ALTER TABLE child_safety_events ADD CONSTRAINT chk_child_safety_email_status CHECK (email_status IN ('PENDING', 'SENT', 'SKIPPED', 'FAILED'));
