-- Shared, immutable targets and personal balances survive transfers and restarts.
CREATE TABLE social_fleet_contract (
 fleet UUID NOT NULL, period INT NOT NULL, code VARCHAR(24) NOT NULL,
 target INT NOT NULL, progress INT NOT NULL DEFAULT 0, reward INT NOT NULL,
 PRIMARY KEY(fleet,period,code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE social_fleet_work (
 fleet UUID NOT NULL, period INT NOT NULL, code VARCHAR(24) NOT NULL, actor UUID NOT NULL,
 amount INT NOT NULL DEFAULT 0, PRIMARY KEY(fleet,period,code,actor)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE social_fleet_unique (
 fleet UUID NOT NULL, period INT NOT NULL, code VARCHAR(24) NOT NULL,
 detail VARCHAR(160) NOT NULL, PRIMARY KEY(fleet,period,code,detail)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE social_fleet_wallet (
 uuid UUID PRIMARY KEY, tokens BIGINT UNSIGNED NOT NULL DEFAULT 0,
 lamp BOOLEAN NOT NULL DEFAULT FALSE, flag BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB;
