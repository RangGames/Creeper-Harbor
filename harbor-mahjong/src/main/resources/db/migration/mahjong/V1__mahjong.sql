-- Harbor-Mahjong 전적 (추가 제안). mode: easy · normal · hard (봇 난이도), room (친구 방)
CREATE TABLE mahjong_record (
    uuid        UUID         NOT NULL,
    mode        VARCHAR(16)  NOT NULL,
    games       INT          NOT NULL DEFAULT 0,
    firsts      INT          NOT NULL DEFAULT 0,
    rank_sum    INT          NOT NULL DEFAULT 0,
    best_score  INT          NOT NULL DEFAULT 0,
    score_sum   BIGINT       NOT NULL DEFAULT 0,
    updated_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (uuid, mode)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
