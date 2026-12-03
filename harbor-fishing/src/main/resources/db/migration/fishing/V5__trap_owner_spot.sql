-- (추가 제안) 통발을 주인에게만 보이는 엔티티로 바꾸어 같은 부표 자리에 여러 사람이 둔다 ('17-1' 3.4).
-- 자리 유니크 키에 주인을 넣는다: 한 사람은 한 자리에 하나만, 다른 사람은 같은 자리에 둘 수 있다.
ALTER TABLE traps
    ADD UNIQUE KEY uq_traps_owner_spot (season, world, x, z, owner),
    DROP INDEX uq_traps_spot;
