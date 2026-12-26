-- V30: the home language a child's hints are also given in. English only unless the parent chooses.
-- Additive and idempotent. Mirrored in db/01-schema.sql.
ALTER TABLE child_profiles ADD COLUMN IF NOT EXISTS hint_language VARCHAR(2) NOT NULL DEFAULT 'en';
ALTER TABLE child_profiles DROP CONSTRAINT IF EXISTS chk_child_profiles_hint_language;
ALTER TABLE child_profiles ADD CONSTRAINT chk_child_profiles_hint_language CHECK (hint_language IN ('en', 'hi', 'gu'));
