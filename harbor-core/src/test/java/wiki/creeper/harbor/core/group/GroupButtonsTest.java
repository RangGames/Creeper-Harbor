package wiki.creeper.harbor.core.group;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GroupButtonsTest {
    @Test
    void previousBackendOnlyOffersTheRelevantReadOnlyMenu() {
        long now = System.currentTimeMillis();
        assertEquals("선단 초대장", GroupButtons.reopen(GroupButtons.register("선단 수락 귀항 ticket", now)));
        assertEquals(
                "선단 신청", GroupButtons.reopen(GroupButtons.register("선단 승인 Alice ticket", now)));
        assertEquals("선단 원정대", GroupButtons.reopen(GroupButtons.register("선단 원정 참가 ticket", now)));
        assertEquals("파티", GroupButtons.reopen(GroupButtons.register("출항", now)));
        assertEquals("동행", GroupButtons.reopen(GroupButtons.register("동행 초대 Alice ticket", now)));
        assertEquals(
                "파티 초대목록", GroupButtons.reopen(GroupButtons.register("파티 초대취소 Alice ticket", now)));
        assertNull(GroupButtons.reopen("group/unknown/" + java.util.UUID.randomUUID()));
    }

    @Test
    void onlyServerIssuedCommandsAreAvailableEvenOnTheSameTick() {
        long now = System.currentTimeMillis();
        String key = GroupButtons.register("/파티 수락 old", now);
        String next = GroupButtons.register("파티 수락 new", now);
        assertNotEquals(key, next);
        assertEquals("파티 수락 old", GroupButtons.resolve(key, now));
        assertEquals("파티 수락 new", GroupButtons.resolve(next, now));
        assertNull(GroupButtons.resolve(key, now + 900000));
        assertNull(GroupButtons.resolve("파티 해산", now));
        assertThrows(IllegalArgumentException.class, () -> GroupButtons.register("/다른명령", now));
        assertThrows(
                IllegalArgumentException.class, () -> GroupButtons.register("선단 목록\n선단 탈퇴", now));
    }
}
