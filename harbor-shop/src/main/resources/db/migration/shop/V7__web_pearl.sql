-- (proposed) The website owns order approval. A receipt and its credit commit together.
CREATE TABLE web_pearl_receipt (
    order_id UUID NOT NULL PRIMARY KEY,
    payment VARCHAR(54) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    uuid UUID NOT NULL,
    amount_krw BIGINT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_web_receipt_owner(uuid,created_at)
) ENGINE=InnoDB;

ALTER TABLE pearl_payment ADD COLUMN refund_hold BOOLEAN NOT NULL DEFAULT FALSE;
