CREATE TABLE social_bond (
    a UUID NOT NULL, b UUID NOT NULL,
    points INT NOT NULL DEFAULT 0,
    PRIMARY KEY (a,b), INDEX bond_other (b)
) ENGINE=InnoDB;
INSERT INTO social_bond(a,b,points)
    SELECT a,b,points FROM social_friend WHERE points>0;

CREATE TABLE social_bond_day (
    a UUID NOT NULL, b UUID NOT NULL, day_id INT NOT NULL,
    task TINYINT NOT NULL, amount INT NOT NULL DEFAULT 0,
    points INT NOT NULL DEFAULT 0, touched BIGINT NOT NULL,
    PRIMARY KEY (a,b,day_id,task)
) ENGINE=InnoDB;

CREATE TABLE social_companion_quest (
    uuid UUID NOT NULL, day_id INT NOT NULL, task TINYINT NOT NULL,
    progress INT NOT NULL DEFAULT 0, chosen BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (uuid,day_id,task)
) ENGINE=InnoDB;

CREATE TABLE social_bond_memory (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    a UUID NOT NULL, b UUID NOT NULL, day_id INT NOT NULL, task TINYINT NOT NULL,
    detail VARCHAR(255) NOT NULL, catch_id UUID NULL,
    UNIQUE KEY bond_event(a,b,catch_id),
    INDEX bond_memory (a,b,id), INDEX crew_catches (b,task,id), INDEX captain_catches (a,task,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE social_companion_catch (
    uuid UUID NOT NULL, catch_id UUID NOT NULL, day_id INT NOT NULL,
    PRIMARY KEY (uuid,catch_id), INDEX daily_catches (uuid,day_id)
) ENGINE=InnoDB;

CREATE TABLE social_companion_reward (
    uuid UUID NOT NULL, ref_id VARCHAR(64) NOT NULL,
    prize VARCHAR(16) NOT NULL, sent BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (uuid,ref_id), INDEX to_mail (uuid,sent)
) ENGINE=InnoDB;
CREATE TABLE social_companion_optout (uuid UUID NOT NULL PRIMARY KEY) ENGINE=InnoDB;
