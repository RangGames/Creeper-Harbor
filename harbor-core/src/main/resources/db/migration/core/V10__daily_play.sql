-- Proposed: a shared daily cursor prevents overlapping transfers and retries from counting twice.
CREATE TABLE daily_play (
 uuid UUID NOT NULL,
 game_day DATE NOT NULL,
 elapsed_ms BIGINT NOT NULL DEFAULT 0,
 through_ms BIGINT NOT NULL DEFAULT 0,
 claimed INT NOT NULL DEFAULT 0,
 PRIMARY KEY (uuid, game_day)
) ENGINE=InnoDB;
