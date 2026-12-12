-- Harbor-Mahjong 랭크전 점수 (추가 제안). rating은 0.1점 단위 정수 (123 = 12.3점)
CREATE TABLE mahjong_rank (
    uuid        UUID         NOT NULL PRIMARY KEY,
    name        VARCHAR(16)  NOT NULL,
    rating      INT          NOT NULL DEFAULT 0,
    games       INT          NOT NULL DEFAULT 0,
    firsts      INT          NOT NULL DEFAULT 0,
    seconds     INT          NOT NULL DEFAULT 0,
    thirds      INT          NOT NULL DEFAULT 0,
    fourths     INT          NOT NULL DEFAULT 0,
    updated_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY mahjong_rank_rating (rating)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
