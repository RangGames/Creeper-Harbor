-- Proposed private forge inventory. The payload tracks its own season for permanent discoveries.
CREATE TABLE IF NOT EXISTS fishing_forge (
    uuid CHAR(36) NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL,
    payload TEXT NOT NULL
);
