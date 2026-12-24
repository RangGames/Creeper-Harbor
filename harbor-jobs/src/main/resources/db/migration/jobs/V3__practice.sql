-- Seasonal practice totals (proposed). Existing characters keep all ranks and currencies.
ALTER TABLE jobs_state
    ADD COLUMN rod_catches INT NOT NULL DEFAULT 0,
    ADD COLUMN sailed_blocks INT NOT NULL DEFAULT 0,
    ADD COLUMN rare_catches INT NOT NULL DEFAULT 0,
    ADD COLUMN production_units INT NOT NULL DEFAULT 0,
    ADD COLUMN fish_sold INT NOT NULL DEFAULT 0;
