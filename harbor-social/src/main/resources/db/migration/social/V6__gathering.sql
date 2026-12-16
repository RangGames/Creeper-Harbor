-- Personal site expiry times and lifetime profile counters (proposed).
CREATE TABLE social_gathering (
    uuid UUID NOT NULL PRIMARY KEY,
    sites MEDIUMTEXT NOT NULL,
    fishing BIGINT NOT NULL DEFAULT 0,
    cooking BIGINT NOT NULL DEFAULT 0,
    gathering BIGINT NOT NULL DEFAULT 0,
    exploring BIGINT NOT NULL DEFAULT 0,
    collecting BIGINT NOT NULL DEFAULT 0
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
