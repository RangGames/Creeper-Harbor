-- Harbor-Social (추가 제안): 친구·인기도·내 정보·소라톡. 운영 중에는 열 추가만 한다.

-- 친구 관계. 한 쌍에 한 줄 (a < b, UUID 문자열 순)
CREATE TABLE social_friend (
    a          UUID         NOT NULL,
    b          UUID         NOT NULL,
    since      TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    points     INT          NOT NULL DEFAULT 0 COMMENT '우정도',
    PRIMARY KEY (a, b),
    INDEX idx_social_friend_b (b)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE social_friend_request (
    sender     UUID         NOT NULL,
    target     UUID         NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (sender, target),
    INDEX idx_social_request_target (target)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE social_block (
    owner      UUID         NOT NULL,
    target     UUID         NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (owner, target)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 내 정보: 친구 코드·한 줄 소개·단짝·인기도 합계
CREATE TABLE social_profile (
    uuid        UUID         NOT NULL PRIMARY KEY,
    code        CHAR(6)      NULL,
    intro       VARCHAR(60)  NULL,
    best_friend UUID         NULL,
    hearts      INT          NOT NULL DEFAULT 0,
    fans        INT          NOT NULL DEFAULT 0,
    UNIQUE KEY uq_social_profile_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 하루 한 번 주는 것 (kind: heart · praise · bottle). 기본 키가 하루 1회를 막는다
CREATE TABLE social_give (
    giver      UUID         NOT NULL,
    kind       VARCHAR(16)  NOT NULL,
    day        DATE         NOT NULL,
    target     UUID         NULL,
    detail     VARCHAR(32)  NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (giver, kind, day),
    INDEX idx_social_give_target (target, kind, day)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 받은 칭찬 카드 종류별 수
CREATE TABLE social_praise (
    uuid       UUID         NOT NULL,
    kind       VARCHAR(16)  NOT NULL,
    count      INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (uuid, kind)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE social_fan (
    fan        UUID         NOT NULL,
    star       UUID         NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (fan, star),
    INDEX idx_social_fan_star (star)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 방명록: 같은 사람에게 하루 한 줄
CREATE TABLE social_guestbook (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner      UUID         NOT NULL,
    writer     UUID         NOT NULL,
    body       VARCHAR(60)  NOT NULL,
    day        DATE         NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_social_guestbook_day (owner, writer, day),
    INDEX idx_social_guestbook_owner (owner, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 내 정보 화면에 보일 다른 모듈 수치 (직업·도감·칭호). 그 플레이어가 있는 서버가 채운다
CREATE TABLE social_snapshot (
    uuid       UUID         NOT NULL PRIMARY KEY,
    data       TEXT         NOT NULL,
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 소라톡 대화방 (kind: dm · group · bottle). dm_key는 1:1 방 중복 방지 (두 UUID를 순서대로 이은 값)
CREATE TABLE social_room (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind       VARCHAR(8)   NOT NULL,
    dm_key     VARCHAR(73)  NULL,
    name       VARCHAR(24)  NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_social_room_dm (dm_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE social_room_member (
    room       BIGINT       NOT NULL,
    uuid       UUID         NOT NULL,
    last_read  BIGINT       NOT NULL DEFAULT 0 COMMENT '마지막으로 읽은 메시지 id',
    joined_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (room, uuid),
    INDEX idx_social_member_uuid (uuid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 메시지 (kind: text · sticker · system). sender NULL = 알림 줄
CREATE TABLE social_message (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    room       BIGINT       NOT NULL,
    sender     UUID         NULL,
    kind       VARCHAR(8)   NOT NULL,
    body       VARCHAR(256) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_social_message_room (room, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 병편지: 모르는 사람에게 가는 편지. receiver가 비어 있으면 아직 바다를 떠다니는 중
CREATE TABLE social_bottle (
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sender       UUID         NOT NULL,
    body         VARCHAR(200) NOT NULL,
    receiver     UUID         NULL,
    created_at   TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    delivered_at TIMESTAMP(3) NULL,
    state        VARCHAR(8)   NOT NULL DEFAULT 'sea' COMMENT 'sea · held · answered · dropped',
    INDEX idx_social_bottle_state (state, id),
    INDEX idx_social_bottle_receiver (receiver)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
