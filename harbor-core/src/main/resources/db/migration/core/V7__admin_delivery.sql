-- Proposed durable mailbox for authorized single-player actions. Claimed before dispatch.
CREATE TABLE admin_delivery (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    season INT NOT NULL,
    target UUID NOT NULL,
    actor VARCHAR(36) NOT NULL,
    origin VARCHAR(64) NOT NULL,
    route VARCHAR(512) NOT NULL,
    arguments TEXT NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'pending',
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    changed_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    INDEX ix_admin_delivery (season, target, state, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
