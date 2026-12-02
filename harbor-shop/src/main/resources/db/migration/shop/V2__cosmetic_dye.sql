-- 치장 염색 (추가 제안). 보관함에서 고른 색 0xRRGGBB, NULL = 모델 기본색. 소유 행과 같이 지워진다
ALTER TABLE cosmetics_owned ADD COLUMN dye INT NULL COMMENT '(추가 제안) 염색 색 0xRRGGBB';
