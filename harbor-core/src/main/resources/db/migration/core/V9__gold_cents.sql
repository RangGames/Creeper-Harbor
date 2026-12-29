-- Preserve all existing whole gold and ledger amounts. The signed remainder
-- makes delta + cent_delta / 100 exact even when a payment carries a whole gold.
ALTER TABLE player_season ADD COLUMN gold_cents TINYINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_gold_cents CHECK (gold_cents < 100);
ALTER TABLE ledger ADD COLUMN cent_delta SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN balance_cents TINYINT UNSIGNED NOT NULL DEFAULT 0;
