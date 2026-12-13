-- (추가 제안) 서버 업적 (content/achievements.yml). 시즌과 무관한 영구 기록이라 season 열이 없고 시즌 초기화 대상이 아니다.
-- progress: 세는 목표의 누적 값 (게이지 목표는 달성 때 목표 값). done_at: 달성 시각 (NULL이면 진행 중).
-- 진행은 지연 쓰기 큐, 달성은 즉시 쓴다.
CREATE TABLE quest_achievement (
    uuid        UUID         NOT NULL,
    achievement VARCHAR(48)  NOT NULL,
    progress    INT          NOT NULL DEFAULT 0,
    done_at     TIMESTAMP(3) NULL,
    updated_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (uuid, achievement),
    INDEX idx_quest_achievement_done (achievement, done_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
