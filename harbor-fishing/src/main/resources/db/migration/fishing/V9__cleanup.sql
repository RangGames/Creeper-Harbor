-- Proposed: recovered litter is recycled at catch time, never traded.
CREATE TABLE fishing_cleanup (
    uuid UUID NOT NULL,
    season INT NOT NULL,
    recovered BIGINT NOT NULL,
    PRIMARY KEY (season, uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
