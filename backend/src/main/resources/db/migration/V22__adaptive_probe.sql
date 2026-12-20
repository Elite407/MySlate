-- Phase 3.5 Step 4 (V22): a disambiguating probe for an ambiguous regrouping diagnosis.
--
-- When one answer fits two bugs (42 - 17 -> 35 is both "smaller from larger" and "forgot to borrow"), the
-- classifier proposes a nearby item on which they give different answers. The probe, its answer key and
-- the candidate explanations are kept server-side on the served item; only the question goes to the child.
-- Additive and idempotent. Mirrored into db/01-schema.sql.

ALTER TABLE adaptive_served_questions
    ADD COLUMN IF NOT EXISTS probe_json TEXT;
