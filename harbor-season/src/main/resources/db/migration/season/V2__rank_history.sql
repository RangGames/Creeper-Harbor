-- Proposed: retain final levels across the reset of player_season.
CREATE TABLE rank_level_history (
    uuid UUID NOT NULL,
    season INT NOT NULL,
    level INT NOT NULL,
    exp BIGINT NOT NULL,
    PRIMARY KEY (season, uuid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
