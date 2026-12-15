-- 소라톡 오픈 채팅 설정 (카카오톡 오픈채팅처럼): 비밀번호·비공개·인원 제한·소개, 부방장, 내보내기, 방 고정, 목록 설정
ALTER TABLE social_room
    ADD COLUMN password    VARCHAR(32)  NULL COMMENT '들어올 때 묻는 비밀번호 (NULL = 없음)',
    ADD COLUMN hidden      BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '비공개: 오픈 채팅 목록에 안 보임 (방 번호·초대로만)',
    ADD COLUMN max_members INT          NULL COMMENT '방장이 정한 인원 (NULL = 기본값)',
    ADD COLUMN intro       VARCHAR(100) NULL COMMENT '방 소개';

ALTER TABLE social_room_member
    ADD COLUMN role   VARCHAR(8) NOT NULL DEFAULT 'member' COMMENT 'member | manager (부방장)',
    ADD COLUMN pinned BOOLEAN    NOT NULL DEFAULT FALSE COMMENT '대화방 목록 맨 위 고정';

-- 내보낸 사람: 다시 들어올 수 없다 (방장·부방장이 풀 수 있음)
CREATE TABLE social_room_ban (
    room      BIGINT       NOT NULL,
    uuid      UUID         NOT NULL,
    banned_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (room, uuid)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 대화방 목록 설정: 정렬 방식, 설명 줄에 보일 항목 (비트)
CREATE TABLE social_talk_pref (
    uuid UUID        NOT NULL PRIMARY KEY,
    sort VARCHAR(16) NOT NULL DEFAULT 'recent',
    lore INT         NOT NULL DEFAULT -1
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
