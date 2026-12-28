-- 물고기 유무와 무관하게 수조의 대표 앵커에 테마를 저장한다.
-- 기존 다중 수조의 테마는 월드에서 실제 앵커를 묶을 때 대표 칸으로 정리한다.
CREATE TABLE housing_tank_theme (
    plot_id BIGINT NOT NULL,
    slot INT NOT NULL,
    theme VARCHAR(96) NOT NULL,
    PRIMARY KEY (plot_id, slot)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO housing_tank_theme (plot_id, slot, theme)
SELECT plot_id, slot, theme FROM housing_display WHERE theme IS NOT NULL;
