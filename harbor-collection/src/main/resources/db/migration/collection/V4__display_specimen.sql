ALTER TABLE housing_display
 ADD COLUMN specimen UUID NULL,
 ADD COLUMN specimen_data MEDIUMBLOB NULL,
 ADD COLUMN specimen_season INT NULL,
 ADD UNIQUE KEY display_specimen (specimen);
