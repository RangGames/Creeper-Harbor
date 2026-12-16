-- Reading a letter never changes the settlement state of its attachment.
ALTER TABLE mailbox
    ADD COLUMN letter_sender VARCHAR(64) NULL,
    ADD COLUMN letter_body TEXT NULL,
    ADD COLUMN read_at TIMESTAMP(3) NULL,
    ADD COLUMN expires_at TIMESTAMP(3) NULL,
    ADD INDEX idx_mail_letters (uuid, read_at, id);
