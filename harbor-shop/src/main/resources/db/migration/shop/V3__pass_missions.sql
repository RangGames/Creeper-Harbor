-- Progress is scoped to the existing player and season. Existing XP and purchases stay intact.
ALTER TABLE season_pass
    ADD COLUMN mission_revision BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN mission_day INT NOT NULL DEFAULT 0,
    ADD COLUMN mission_week INT NOT NULL DEFAULT 0,
    ADD COLUMN daily_fish INT NOT NULL DEFAULT 0,
    ADD COLUMN daily_uncommon INT NOT NULL DEFAULT 0,
    ADD COLUMN weekly_fish INT NOT NULL DEFAULT 0,
    ADD COLUMN weekly_uncommon INT NOT NULL DEFAULT 0,
    ADD COLUMN fishing_days INT NOT NULL DEFAULT 0;
