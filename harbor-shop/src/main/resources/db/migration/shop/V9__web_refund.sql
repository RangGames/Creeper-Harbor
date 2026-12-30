-- Persist the last outcome with the lot mutation so lost responses can be replayed.
ALTER TABLE web_pearl_receipt
    ADD COLUMN refund_attempt INT NOT NULL DEFAULT 0,
    ADD COLUMN refund_result VARCHAR(16) NOT NULL DEFAULT 'none';
