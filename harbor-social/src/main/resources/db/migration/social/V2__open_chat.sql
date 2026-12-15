-- 소라톡 오픈 채팅: 누구나 목록에서 찾아 들어오는 방 (kind = open). owner = 방장 (제목을 바꿀 수 있음)
ALTER TABLE social_room
    ADD COLUMN owner UUID NULL,
    ADD INDEX idx_social_room_kind (kind, id);
