-- Proposed. A grant belongs to one stint of membership. Expiry is epoch milliseconds.
CREATE TABLE housing_build_right (
 fleet UUID NOT NULL, actor UUID NOT NULL, joined BIGINT NOT NULL,
 permission VARCHAR(16) NOT NULL, until_ms BIGINT NOT NULL, allowed BOOLEAN NOT NULL,
 PRIMARY KEY(fleet,actor,permission)
) ENGINE=InnoDB;

-- The current version is stored alongside the block in its chunk. Rows never authorize edits.
CREATE TABLE housing_build_edit (
 seq BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, revision UUID NOT NULL UNIQUE,
 fleet UUID NOT NULL, plot BIGINT NOT NULL, actor UUID NOT NULL, nickname VARCHAR(64) NOT NULL,
 at_ms BIGINT NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL,
 before_data TEXT NOT NULL, after_data TEXT NOT NULL, previous VARCHAR(96) NOT NULL,
 decor TEXT NOT NULL, undone BOOLEAN NOT NULL DEFAULT FALSE,
 INDEX personal(fleet,plot,actor,undone,seq), INDEX recent(fleet,plot,at_ms), INDEX expiry(at_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
