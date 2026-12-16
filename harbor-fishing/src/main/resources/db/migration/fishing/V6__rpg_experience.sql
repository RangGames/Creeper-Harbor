-- Seasonal first kill and uncredited millionths of base RPG experience (proposed).
ALTER TABLE fishing_state
    ADD COLUMN crab_defeated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN rpg_remainder INT NOT NULL DEFAULT 0;
