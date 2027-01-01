-- One scorecard per finished court match, including forfeits (proposed).
CREATE TABLE volley_match (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    card JSON NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
