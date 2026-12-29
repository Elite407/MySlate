-- V35: the day of the month a family plan renews on. Without it, a plan bought on 31 January moved to the 28th in
-- February and stayed there. Older plans keep NULL and renew on the day they already have. Mirrored in db/01-schema.sql.
ALTER TABLE family_subscriptions ADD COLUMN IF NOT EXISTS billing_day SMALLINT;
ALTER TABLE family_subscriptions DROP CONSTRAINT IF EXISTS chk_family_sub_billing_day;
ALTER TABLE family_subscriptions ADD CONSTRAINT chk_family_sub_billing_day CHECK (billing_day BETWEEN 1 AND 31);
