CREATE TABLE yoonseul_first (
 species VARCHAR(128) NOT NULL PRIMARY KEY,
 owner UUID NOT NULL,
 catcher VARCHAR(64) NOT NULL,
 found_ms BIGINT NOT NULL
) ENGINE=InnoDB;
CREATE TABLE yoonseul_personal (
 owner UUID NOT NULL,
 species VARCHAR(128) NOT NULL,
 found_ms BIGINT NOT NULL,
 PRIMARY KEY(owner,species)
) ENGINE=InnoDB;
