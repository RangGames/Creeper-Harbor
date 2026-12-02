-- 해저 유적 던전 (기획: 탭 4 "단계별 방 구성 던전, 산소 관리 + 퍼즐 + 유적 어종, 일일 입장 제한").
-- 표 구성은 모두 추가 제안이다. 보스 마이그레이션과 번호가 겹치지 않게 V20부터 쓴다.
-- season 열이 있는 표는 content/season/reset_plan.yml에 있다:
--   dungeon_run · dungeon_member = archive_reset, dungeon_record = keep (시즌별 기록 이월)

-- 던전 진행 감사·복구용. 시작·방 이동·종료 때만 비동기로 쓴다.
CREATE TABLE dungeon_run (
    run_id      UUID          NOT NULL,
    dungeon_id  VARCHAR(96)   NOT NULL,
    season      INT           NOT NULL,
    server      VARCHAR(32)   NOT NULL,
    cell        INT           NOT NULL,
    leader      UUID          NOT NULL,
    party_size  INT           NOT NULL,
    state       VARCHAR(16)   NOT NULL,   -- RUNNING · CLEARED · FAILED · ABORTED
    room        INT           NOT NULL DEFAULT 0,
    started_at  TIMESTAMP(3)  NOT NULL,
    ended_at    TIMESTAMP(3)  NULL,
    duration_ms BIGINT        NULL,
    PRIMARY KEY (run_id),
    INDEX idx_dungeon_run_server (server, state),
    INDEX idx_dungeon_run_season (season)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 참가자. 입장 횟수 키와 주차는 비정상 종료 때 되돌리기용, 돌아갈 위치는 재접속 복귀용.
CREATE TABLE dungeon_member (
    run_id      UUID          NOT NULL,
    uuid        UUID          NOT NULL,
    season      INT           NOT NULL,
    entry_key   VARCHAR(96)   NOT NULL,
    entry_week  INT           NOT NULL,
    rewarded    BOOLEAN       NOT NULL DEFAULT FALSE,
    ret_world   VARCHAR(64)   NOT NULL,
    ret_x       DOUBLE        NOT NULL,
    ret_y       DOUBLE        NOT NULL,
    ret_z       DOUBLE        NOT NULL,
    ret_yaw     FLOAT         NOT NULL,
    ret_pitch   FLOAT         NOT NULL,
    PRIMARY KEY (run_id, uuid),
    INDEX idx_dungeon_member_uuid (uuid),
    INDEX idx_dungeon_member_season (season)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 시즌별 클리어 횟수와 최고 기록.
CREATE TABLE dungeon_record (
    dungeon_id  VARCHAR(96)   NOT NULL,
    uuid        UUID          NOT NULL,
    season      INT           NOT NULL,
    clears      INT           NOT NULL DEFAULT 0,
    best_ms     BIGINT        NULL,
    PRIMARY KEY (dungeon_id, uuid, season),
    INDEX idx_dungeon_record_best (dungeon_id, season, best_ms)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
