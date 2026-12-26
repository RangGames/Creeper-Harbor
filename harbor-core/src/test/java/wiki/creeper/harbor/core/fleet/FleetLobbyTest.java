package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class FleetLobbyTest {
    @Test
    void sameCommandsAndArgumentRulesOnEveryBackend() {
        for (String input :
                List.of("가입", "수락", "초대거절", "신청취소", "위임", "탈퇴", "초대취소", "명단", "내신청", "보낸초대", "원정"))
            assertTrue(FleetText.COMMANDS.contains(input));
        assertEquals("생성", FleetCommands.command("창설"));
        assertEquals("명단", FleetCommands.command("선단원"));
        assertFalse(FleetCommands.valid("탈퇴", "확인", "입력"));
        assertFalse(FleetCommands.valid("위임", "member", "잘못된확인"));
        assertFalse(FleetCommands.valid("직책", "member", ""));
        assertTrue(FleetCommands.valid("위임", "member", "확인"));
        assertTrue(FleetCommands.valid("공지", "오늘", "선단 부두에서 만나요"));
    }

    @Test
    void rankChangesUpdateCommandDiscovery() {
        assertTrue(
                FleetSuggestions.actions(-1).containsAll(List.of("초대장", "가입", "생성", "수락", "내신청")));
        assertFalse(FleetSuggestions.actions(-1).contains("채팅"));
        assertTrue(FleetSuggestions.actions(0).contains("채팅"));
        assertFalse(FleetSuggestions.actions(0).contains("초대"));
        assertTrue(FleetSuggestions.actions(3).containsAll(List.of("초대", "승인", "신청", "직책")));
        assertFalse(FleetSuggestions.actions(3).contains("위임"));
        assertTrue(FleetSuggestions.actions(4).contains("위임"));
        assertFalse(FleetSuggestions.actions(4).contains("탈퇴"));
    }

    @Test
    void promptsDoNotSkipCostConfirmation() {
        assertTrue(FleetViews.input("생성", "갈매기", 10));
        assertFalse(FleetViews.input("생성", "갈매기 확인", 10));
        assertFalse(FleetViews.input("초대", "Alice user", 16));
        assertTrue(FleetViews.input("공지", "다음 모임은 부두에서", 60));
        assertFalse(FleetViews.input("공지", "첫줄\n둘째줄", 60));
        assertTrue(FleetViews.input("원정 모집", "산호 군도", 24));
        assertFalse(FleetViews.input("원정 모집", "가".repeat(25), 24));
        assertTrue(FleetManagement.interactive("직책", ""));
        assertTrue(FleetManagement.interactive("추방", ""));
        assertFalse(FleetManagement.interactive("위임", "확인"));
        assertFalse(FleetManagement.interactive("수락", ""));
        assertFalse(FleetCommands.valid("수락", "갈매기", "추가 인자"));
    }
}
