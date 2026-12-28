-- Existing rows and older servers use NULL during the rolling upgrade.
ALTER TABLE player_log ADD COLUMN event_id UUID NULL UNIQUE;
