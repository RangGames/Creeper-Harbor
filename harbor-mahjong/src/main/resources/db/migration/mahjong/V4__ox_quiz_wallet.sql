-- Previous runs already paid out physical coins. Only new runs earn points.
CREATE TABLE ox_quiz_wallet (
    uuid UUID NOT NULL PRIMARY KEY,
    points BIGINT NOT NULL DEFAULT 0 CHECK (points >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
