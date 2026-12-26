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
}
