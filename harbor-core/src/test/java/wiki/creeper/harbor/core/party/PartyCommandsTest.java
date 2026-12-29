package wiki.creeper.harbor.core.party;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.PartyRoles;
import wiki.creeper.harbor.core.api.PartyService.Role;

class PartyCommandsTest {
    @Test
    void onlyAvailableControlsAreSuggested() {
        var guest = PartyCommands.actions(false, false, true, false, false);
        assertTrue(guest.containsAll(List.of("수락", "거절", "초대", "만들기")));
        assertFalse(guest.contains("추방"));
        var crew = PartyCommands.actions(true, false, false, false, false);
        assertTrue(crew.containsAll(List.of("역할", "나가기", "채팅")));
        assertFalse(crew.contains("초대"));
        assertTrue(
                PartyCommands.actions(true, true, false, true, false)
                        .containsAll(List.of("관리", "초대목록", "위임", "초대취소")));
        assertFalse(PartyCommands.actions(true, true, false, false, true).contains("초대"));
    }

    @Test
    void combatNamesMatchExistingWireKeys() {
        for (var role : PartyRoles.ROLES) {
            assertEquals(role, PartyRoles.parse(PartyRoles.label(role)).orElseThrow());
            assertEquals(role, PartyRoles.parse(PartyRoles.key(role)).orElseThrow());
        }
        assertEquals(Role.REELER, PartyRoles.parse("anchor").orElseThrow());
        assertEquals("위임", PartyCommands.key("promote"));
        assertEquals("초대", PartyCommands.key("INVITE"));
        assertEquals("나가기", PartyCommands.key("탈퇴"));
    }

    @Test
    void dialogsReplaceListsButNotExistingCommandsWithArguments() {
        for (String name :
                List.of(
                        "",
                        "정보",
                        "목록",
                        "역할",
                        "초대",
                        "초대취소",
                        "초대목록",
                        "채팅",
                        "도움말",
                        "help",
                        "kick",
                        "transfer",
                        "invites",
                        "manage",
                        "list")) {
            assertTrue(PartyMenu.handles(PartyCommands.key(name), 1), name);
        }
        assertTrue(PartyMenu.handles("관리", 2));
        for (String direct : List.of("초대", "역할", "추방", "위임", "수락", "거절", "채팅", "초대취소"))
            assertFalse(PartyMenu.handles(direct, 2));
        for (String direct : List.of("만들기", "나가기", "해산", "수락", "거절"))
            assertFalse(PartyMenu.handles(direct, 1));
        assertFalse(PartyMenu.handles("역할", 3));
        assertFalse(PartyMenu.handles("관리", 3));
    }

    @Test
    void expirationIsRoundedUpOnlyForUnexpiredInvitations() {
        assertEquals(2, PartyInvites.seconds(2001, 1000));
        assertEquals(1, PartyInvites.seconds(2000, 1000));
        assertEquals(1, PartyInvites.seconds(1001, 1000));
        assertEquals(0, PartyInvites.seconds(1000, 1000));
        assertEquals(0, PartyInvites.seconds(500, 1000));
    }
}
