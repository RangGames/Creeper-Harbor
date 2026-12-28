-- A manual batch can outlive its original session and all of its mail.
CREATE TABLE fishing_trap_progress (
    owner UUID NOT NULL,
    season INT NOT NULL,
    ref_id VARCHAR(128) NOT NULL,
    payload MEDIUMTEXT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (owner, season, ref_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
