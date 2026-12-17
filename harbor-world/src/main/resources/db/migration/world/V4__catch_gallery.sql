-- A display is a memory of the owner's catch, never a second item.
ALTER TABLE housing_profile
    ADD COLUMN exhibit_owner UUID NULL,
    ADD COLUMN exhibit_fish VARCHAR(96) NULL,
    ADD COLUMN exhibit_cm DOUBLE NULL,
    ADD COLUMN exhibit_quality TINYINT NULL,
    ADD COLUMN exhibit_story VARCHAR(240) NULL;
