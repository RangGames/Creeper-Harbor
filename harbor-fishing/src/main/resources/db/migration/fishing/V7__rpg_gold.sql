-- Seasonal fractional gold from damage shares, measured in millionths (proposed).
ALTER TABLE fishing_state ADD COLUMN rpg_gold_remainder INT NOT NULL DEFAULT 0;
