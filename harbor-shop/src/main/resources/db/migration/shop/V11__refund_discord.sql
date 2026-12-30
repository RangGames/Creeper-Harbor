-- Capture each transition, including holds released between two Discord polls.
CREATE TABLE pearl_refund_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id UUID NOT NULL,
    attempt INT NOT NULL,
    event_kind VARCHAR(16) NOT NULL,
    public_reason VARCHAR(200) NOT NULL DEFAULT '',
    paid BIGINT NOT NULL,
    free_balance BIGINT NOT NULL,
    held BIGINT NOT NULL,
    UNIQUE KEY uq_refund_event (order_id,attempt,event_kind)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
