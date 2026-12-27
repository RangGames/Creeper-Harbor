-- Retain coordinates until the island host has removed the retired tank blocks (proposed).
ALTER TABLE housing_plot ADD COLUMN IF NOT EXISTS pending_tanks TEXT NULL;
