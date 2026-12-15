-- 소라톡 1:1 대화 내역 삭제: 이 멤버에게는 cleared 이하 id의 메시지가 보이지 않는다 (상대에게는 그대로 남음)
ALTER TABLE social_room_member
    ADD COLUMN cleared BIGINT NOT NULL DEFAULT 0 COMMENT '이 id까지의 메시지는 이 멤버에게 숨김';
