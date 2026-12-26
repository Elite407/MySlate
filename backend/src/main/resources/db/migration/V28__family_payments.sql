-- V28: receipts for the family plan. The only checkout today is a labelled simulation, so every row
-- is SIMULATED and no money moves. Additive and idempotent. Mirrored in db/01-schema.sql and db/02-indexes.sql.
ALTER TABLE family_subscriptions ADD COLUMN IF NOT EXISTS payment_method VARCHAR(30);

CREATE TABLE IF NOT EXISTS family_payments (
    id              SERIAL PRIMARY KEY,
    parent_id       INTEGER       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    subscription_id INTEGER       REFERENCES family_subscriptions(id) ON DELETE SET NULL,
    reference       VARCHAR(40)   NOT NULL UNIQUE,
    provider        VARCHAR(20)   NOT NULL DEFAULT 'SIMULATED',
    method          VARCHAR(30)   NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    amount          NUMERIC(10,2) NOT NULL,
    currency        VARCHAR(3)    NOT NULL DEFAULT 'INR',
    period_start    TIMESTAMP     NOT NULL,
    period_end      TIMESTAMP     NOT NULL,
    created_at      TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_family_payments_provider CHECK (provider IN ('SIMULATED', 'RAZORPAY', 'STRIPE')),
    CONSTRAINT chk_family_payments_status   CHECK (status IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT chk_family_payments_amount   CHECK (amount >= 0),
    CONSTRAINT chk_family_payments_period   CHECK (period_end > period_start)
);

CREATE INDEX IF NOT EXISTS idx_family_payments_parent ON family_payments(parent_id, id DESC);
