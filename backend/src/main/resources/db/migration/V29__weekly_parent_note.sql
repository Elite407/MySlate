-- V29: the optional weekly note to parents. Off until the parent turns it on, because the email names the
-- child. Additive and idempotent. Mirrored in db/01-schema.sql.
CREATE TABLE IF NOT EXISTS parent_weekly_note_settings (
    parent_id  INTEGER     PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    enabled    BOOLEAN     NOT NULL DEFAULT FALSE,
    stop_token VARCHAR(64) NOT NULL UNIQUE,
    updated_at TIMESTAMP   NOT NULL DEFAULT NOW()
);

-- One row per note sent. The unique key is what stops a second email for the same week.
CREATE TABLE IF NOT EXISTS parent_weekly_notes (
    id         SERIAL    PRIMARY KEY,
    parent_id  INTEGER   NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    week_start DATE      NOT NULL,
    sent_at    TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_parent_weekly_notes_week UNIQUE (parent_id, week_start)
);
