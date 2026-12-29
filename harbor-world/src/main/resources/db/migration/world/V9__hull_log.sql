-- Per-ship odometer and fractional wear (proposed).
ALTER TABLE ships ADD COLUMN voyage_m DOUBLE NOT NULL DEFAULT 0,
                  ADD COLUMN hull_wear DOUBLE NOT NULL DEFAULT 0;
