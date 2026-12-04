-- 부두 꾸미기·방문 관리 (추가 제안). 플롯과 함께 이월된다.

-- 부두 이름·인사말·개인 시간·날씨, 누적 방문 수 (방문객 1명이 하루 1회)
CREATE TABLE housing_profile (
    plot_id    BIGINT       NOT NULL PRIMARY KEY,
    name       VARCHAR(64)  NOT NULL DEFAULT '',
    greeting   VARCHAR(160) NOT NULL DEFAULT '',
    time_mode  VARCHAR(12)  NOT NULL DEFAULT 'DEFAULT',
    weather    VARCHAR(12)  NOT NULL DEFAULT 'DEFAULT',
    visits     INT          NOT NULL DEFAULT 0,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 출입 금지 목록: 들어올 수 없고 들어와 있으면 길로 내보낸다
CREATE TABLE housing_ban (
    plot_id  BIGINT    NOT NULL,
    uuid     UUID      NOT NULL,
    added_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (plot_id, uuid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 방문 기록: 방문객 1명이 플롯 1곳에 하루 1회만 센다
CREATE TABLE housing_visit (
    plot_id BIGINT NOT NULL,
    uuid    UUID   NOT NULL,
    day     DATE   NOT NULL,
    PRIMARY KEY (plot_id, uuid, day),
    INDEX idx_housing_visit_day (day)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
