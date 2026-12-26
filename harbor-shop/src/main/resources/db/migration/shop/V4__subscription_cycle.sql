-- Proposed: only the purchase that owns the current period can suspend or restore it.
-- Leave existing periods intact. Their next confirmed purchase binds an exact line ID.
ALTER TABLE subscriptions
    ADD COLUMN payment_tx_id VARCHAR(80) NULL,
    ADD COLUMN suspended_state VARCHAR(16) NULL;
