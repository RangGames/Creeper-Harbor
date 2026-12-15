-- 오늘의 운세 (추가 제안). 운세 소라에서 하루 한 번 뽑은 결과를 그대로 저장해 모든 서버가 같은 풀이를 읽는다.
CREATE TABLE social_fortune (
    uuid          UUID         NOT NULL,
    day           DATE         NOT NULL COMMENT '게임 날짜 (일일 초기화 기준)',
    grade         VARCHAR(8)   NOT NULL COMMENT 'great · good · fair · small · bad',
    focus         VARCHAR(12)  NOT NULL COMMENT '오늘의 운 (분야)',
    stars         VARCHAR(32)  NOT NULL COMMENT '분야별 별 (fishing,wealth,bond,craft,adventure 순)',
    fish          VARCHAR(64)  NULL COMMENT '행운의 물고기',
    place         VARCHAR(64)  NULL COMMENT '행운의 장소 (지역)',
    lucky_hour    TINYINT      NOT NULL,
    lucky_number  TINYINT      NOT NULL,
    phrases       VARCHAR(32)  NOT NULL COMMENT '문구 조각 번호 (인사,분야,맺음,NPC)',
    mission       VARCHAR(12)  NULL COMMENT '흉일 때 액땜 미션',
    progress      INT          NOT NULL DEFAULT 0,
    cleared       BOOLEAN      NOT NULL DEFAULT FALSE,
    charm_used    BOOLEAN      NOT NULL DEFAULT FALSE,
    bragged       BOOLEAN      NOT NULL DEFAULT FALSE,
    lucky_catches INT          NOT NULL DEFAULT 0,
    created_at    TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (uuid, day),
    INDEX idx_social_fortune_day (day, grade)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 운세 도장·부적과 업적용 누적 수
CREATE TABLE social_fortune_stats (
    uuid       UUID NOT NULL PRIMARY KEY,
    stamps     INT  NOT NULL DEFAULT 0,
    charms     INT  NOT NULL DEFAULT 0,
    great      INT  NOT NULL DEFAULT 0 COMMENT '대길 횟수',
    cleared    INT  NOT NULL DEFAULT 0 COMMENT '액땜 성공 횟수'
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 궁합 (그날 두 사람, a < b)
CREATE TABLE social_fortune_match (
    day        DATE NOT NULL,
    a          UUID NOT NULL,
    b          UUID NOT NULL,
    score      INT  NOT NULL,
    PRIMARY KEY (day, a, b),
    INDEX idx_social_fortune_match_b (day, b)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
