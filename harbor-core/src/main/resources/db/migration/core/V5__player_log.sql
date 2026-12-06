-- 플레이어 행동 기록 (추가 제안). 접속·채팅·명령어·사망·아이템·상자·월드 이동·모듈 게임 이벤트·관리 조작을 한 곳에 남긴다.
-- 서버마다 모아서 몇 초에 한 번 묶어 쓴다. 보관 기간이 지난 행은 매일 한 서버가 지운다 (balance.yml player_log.retention_days).
CREATE TABLE player_log (
    id         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    uuid       UUID          NOT NULL,
    server     VARCHAR(32)   NOT NULL,
    category   VARCHAR(16)   NOT NULL COMMENT 'session · chat · command · death · item · container · world · block · admin · 모듈 ID',
    action     VARCHAR(64)   NOT NULL,
    detail     VARCHAR(1024) NULL,
    world      VARCHAR(64)   NULL,
    x          INT           NULL,
    y          INT           NULL,
    z          INT           NULL,
    created_at TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_player_log_player (uuid, id),
    INDEX idx_player_log_category (uuid, category, id),
    INDEX idx_player_log_created (created_at),
    INDEX idx_player_log_place (world, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
