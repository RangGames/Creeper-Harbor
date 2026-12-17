-- Proposed: durable opt-out and cross-server daily quota for friend letters.
CREATE TABLE economy_post_preference (
    uuid UUID NOT NULL PRIMARY KEY,
    accepts BOOLEAN NOT NULL DEFAULT TRUE,
    sent_day DATE NULL,
    sent_count INT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Proposed: one anonymous wanted notice per player, no stock or escrow.
CREATE TABLE economy_wanted (
    uuid UUID NOT NULL PRIMARY KEY,
    item_name VARCHAR(128) NOT NULL,
    quantity INT NOT NULL,
    game_day DATE NOT NULL,
    INDEX idx_wanted_day (game_day,item_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
