-- Optional display metadata, never used to authorize a credit or a refund.
ALTER TABLE web_pearl_receipt
    ADD COLUMN payment_provider VARCHAR(16) NULL,
    ADD COLUMN player_name VARCHAR(16) NULL;
