-- 부두 방문객 허용·방명록 (추가 제안). 플롯과 함께 이월된다.

-- 방문객이 쓸 수 있는 것 (비트: 1 문·다락문·울타리 문, 2 버튼·레버, 4 소리 블록·주크박스)
ALTER TABLE housing_profile ADD COLUMN visitor_flags INT NOT NULL DEFAULT 1;

-- 방명록: 방문객 1명이 플롯 1곳에 하루 1개
CREATE TABLE housing_guestbook (
    entry_id   BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    plot_id    BIGINT       NOT NULL,
    uuid       UUID         NOT NULL,
    name       VARCHAR(32)  NOT NULL,
    message    VARCHAR(160) NOT NULL,
    day        DATE         NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_housing_guestbook_day (plot_id, uuid, day),
    INDEX idx_housing_guestbook_plot (plot_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
