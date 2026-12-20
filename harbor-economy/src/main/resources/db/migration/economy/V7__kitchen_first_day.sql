-- First successful local cooking date (proposed). Existing dates are unknown.
ALTER TABLE kitchen_recipe ADD COLUMN first_day DATE NULL;
