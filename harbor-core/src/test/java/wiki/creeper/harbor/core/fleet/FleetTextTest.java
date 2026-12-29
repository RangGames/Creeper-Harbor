package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class FleetTextTest {
    @Test
    void commandSuggestionsAreScoped() {
        assertEquals(List.of("원정대", "원정"), FleetText.suggestions("원"));
        assertEquals(List.of("출고"), FleetText.suggestions("창고 출"));
        assertEquals(List.of("입고", "출고"), FleetText.suggestions("창고 "));
        assertEquals(List.of("부선장"), FleetText.suggestions("직책 Tester 부"));
        assertEquals(7, FleetText.suggestions("도움말 ").size());
        assertEquals(FleetPlay.BUFFS, FleetText.suggestions("버프 "));
        assertFalse(FleetText.COMMANDS.contains("문양저장"));
        assertEquals(List.of("켜기", "끄기", "상태"), FleetText.suggestions("채팅 "));
        assertEquals(List.of("끄기"), FleetText.suggestions("채널 끄"));
    }

    @Test
    void suggestionsKeepActionsButDropEditableArguments() {
        assertEquals("창고 입고 ", FleetText.suggestion("창고 입고 수량"));
        assertEquals("원정 모집 ", FleetText.suggestion("원정 모집 목적지"));
        assertEquals("원정 참가", FleetText.suggestion("원정 참가"));
        assertEquals("위임 ", FleetText.suggestion("위임 닉네임"));
        assertEquals("탈퇴", FleetText.suggestion("탈퇴"));
    }

    @Test
    void pageOnlyOffersMoreWhenAnotherRowExists() {
        var rows = IntStream.range(0, 11).mapToObj(String::valueOf).toList();
        assertFalse(FleetViews.View.page(null, rows.subList(0, 10), false).more());
        var latest = FleetViews.View.page(null, rows, true);
        assertTrue(latest.more());
        assertEquals(10, latest.rows().size());
        assertEquals("9", latest.rows().getFirst());
        assertEquals("0", latest.rows().getLast());
        assertEquals("0", FleetViews.View.page(null, rows, false).rows().getFirst());
    }
}
