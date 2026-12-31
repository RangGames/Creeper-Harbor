package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class FleetMenuTest {
    @Test
    void darkSamplesKeepTheirHexCaptionOutsideTheBitmapFont() {
        for (String hex :
                List.of("000000", "010203", "040F00", "111827", "3F3F3F", "404040", "FFFFFF")) {
            var label = FleetBadge.sample(hex);
            var sample = (net.kyori.adventure.text.TextComponent) label.children().getFirst();
            var caption = (net.kyori.adventure.text.TextComponent) label.children().getLast();
            assertNull(label.font());
            assertNull(label.color());
            assertEquals("#" + hex, caption.content());
            assertEquals("harbor:fleet", sample.font().asString());
            int rgb = sample.color().value();
            assertTrue(rgb == 0 || (rgb & 0xC0C0C0) != 0);
            int band = sample.content().charAt(0) - 0xE711;
            assertEquals(Integer.parseInt(hex, 16), rgb >>> (band * 2));
        }
    }

    private static FleetStore.Crew crew(UUID id, int rank, long closing, long since, String badge) {
        return new FleetStore.Crew(
                id, "파도", rank, 10, 2, 1, 0, 0, 0, badge, "", "", "승인", false, "", 0, 0, closing,
                since);
    }

    @Test
    void helpRoutesOpenListsAndReviewsInsteadOfCommitting() {
        assertEquals("대화", FleetText.guideAction("채널 켜기"));
        assertEquals("초대장", FleetText.guideAction("수락 선단명"));
        assertEquals("신청", FleetText.guideAction("거절 닉네임"));
        assertEquals("명단", FleetText.guideAction("추방 닉네임 사유"));
        assertEquals("내신청", FleetText.guideAction("신청취소 선단명"));
        assertEquals("보낸초대", FleetText.guideAction("초대취소 닉네임"));
        assertEquals("원정대", FleetText.guideAction("원정 종료"));
        assertEquals("보급고", FleetText.guideAction("창고 출고 수량"));
        assertEquals("축제 확인", FleetText.guideAction("축제"));
        assertEquals("문양", FleetText.guideAction("저장"));
        for (var topic : FleetText.TOPICS) {
            for (var entry : topic.entries()) {
                String target = FleetText.guideAction(entry.syntax());
                assertTrue(
                        FleetViews.READ.contains(target)
                                || FleetViews.FORMS.contains(target)
                                || Set.of("상점", "생성", "부두").contains(target),
                        entry.syntax());
            }
        }
    }

    @Test
    void oneOffChatIsBoundToTheDisplayedFleet() {
        assertTrue(FleetSuggestions.actions(-1).contains("대화"));
        assertFalse(FleetSuggestions.actions(-1).contains("채팅"));
        var shown = UUID.randomUUID();
        assertTrue(FleetChannel.canSend(null, shown));
        assertTrue(FleetChannel.canSend(new FleetChannel.Selection(shown, false), shown));
        assertFalse(FleetChannel.canSend(new FleetChannel.Selection(shown, true), shown));
        assertFalse(FleetChannel.canSend(FleetChannel.Selection.saved("broken"), shown));
        assertFalse(
                FleetChannel.canSend(new FleetChannel.Selection(UUID.randomUUID(), false), shown));
    }

    @Test
    void formsRejectExtraArgumentsAndKeepManualActionsWorking() {
        assertTrue(FleetCommands.valid("축제", "", ""));
        assertTrue(FleetCommands.valid("축제", "확인", ""));
        assertFalse(FleetCommands.valid("축제", "확인", "값"));
        assertTrue(FleetCommands.valid("생성", "물결", "확인"));
        assertFalse(FleetViews.input("생성", "물결 확인", 10));
        assertTrue(FleetViews.input("조회", "Offline_User", 16));
        assertFalse(FleetViews.input("조회", "User test", 16));
        assertFalse(FleetViews.input("초대", "Alice\n", 16));
        assertTrue(FleetViews.input("채팅", "안녕하세요 반가워요", 100));
        assertFalse(FleetViews.input("채팅", "메시지\r추가", 100));
        for (String invalid : List.of("", "0", "01", "-1", "65", "123", "1 2", "3\n"))
            assertFalse(FleetForms.validQuantity(invalid));
        for (int n = 1; n <= 64; n++) assertTrue(FleetForms.validQuantity(Integer.toString(n)));
        assertEquals(List.of("예약"), FleetForms.dissolution(0, 123));
        assertEquals(List.of("취소"), FleetForms.dissolution(124, 123));
        assertEquals(List.of("취소", "확정"), FleetForms.dissolution(123, 123));
    }

    @Test
    void pageBindsTheExactRequestsWithoutLeakingTheLookaheadRow() {
        var owner = UUID.randomUUID();
        List<FleetViews.Entry> requests = new ArrayList<>();
        for (int i = 0; i <= 10; i++)
            requests.add(
                    new FleetRequests.Request("파도" + i, UUID.randomUUID(), owner, 5000 + i, "선장"));
        var view = FleetViews.View.choices(null, requests);
        requests.clear();
        assertEquals(10, view.rows().size());
        assertEquals(10, view.entries().size());
        assertEquals(10, view.tickets().size());
        assertTrue(view.more());
        assertFalse(view.tickets().containsKey("파도10"));
        for (int i = 0; i < 10; i++) {
            var request = assertInstanceOf(FleetRequests.Request.class, view.entries().get(i));
            assertEquals(owner, request.guest());
            assertEquals("파도" + i, request.name());
            assertEquals(request.fleet() + "_" + (5000 + i), view.tickets().get(request.name()));
            assertTrue(FleetCommands.valid("초대거절", request.name(), request.ticket()));
        }
        assertEquals("초대장 2", FleetScreen.route("초대장", 2));
        assertEquals("초대장", FleetScreen.route("초대장", 1));
        assertEquals(1, FleetScreen.page("초대장", ""));
        assertEquals(99, FleetScreen.page("초대장", "99"));
        assertEquals(1, FleetScreen.page("조회", "99"));
        assertFalse(FleetViews.View.choices(null, List.of()).more());
        assertFalse(FleetViews.View.choices(null, view.entries()).more());
    }

    @Test
    void anApplicationCannotBecomeAnInstantJoin() {
        var listed =
                new FleetViews.Listing(UUID.randomUUID(), "물결", "승인", true, false, "소개 내용 · 자유", 0);
        assertTrue(listed.canApply("물결", "승인", false));
        assertFalse(listed.canApply("물결", "자유", false));
        assertFalse(listed.canApply("물결", "승인", true));
        assertFalse(listed.canApply("다른선단", "승인", false));
        assertFalse(listed.canApply("물결", "", false));
    }

    @Test
    void membershipAndOfficerChangesInvalidateOldControls() {
        UUID id = UUID.randomUUID();
        var shown = crew(id, 4, 0, 50, "");
        var badge = new FleetBadge(shown);
        assertTrue(FleetDecision.matches(shown, shown));
        for (var stale :
                List.of(
                        crew(id, 3, 0, 50, ""),
                        crew(id, 4, 100, 50, ""),
                        crew(id, 4, 0, 51, ""),
                        crew(UUID.randomUUID(), 4, 0, 50, ""))) {
            assertFalse(FleetDecision.matches(shown, stale));
            assertFalse(badge.matches(stale));
        }
        assertFalse(badge.matches(crew(id, 4, 0, 50, "ABCDEF".repeat(64))));
        var target = new FleetViews.Person(UUID.randomUUID(), "Alice", 1, 100, 99);
        var check = target.management(shown);
        assertEquals(target.id(), check.member());
        assertEquals(99, check.since());
        assertEquals(4, check.officer());
        assertEquals(50, check.officerSince());
        assertEquals(1, check.grade());
        assertEquals(id, check.fleet());
        assertFalse(check.closing());
    }

    @Test
    void badgeControlsOnlyAcceptButtonsOnTheirOwnRevision() {
        String prefix = FleetBadge.PREFIX + UUID.randomUUID() + "/";
        for (int i = 0; i < 72; i++) assertEquals(i, FleetBadge.buttonNumber(prefix, prefix + i));
        for (String path :
                List.of(
                        prefix,
                        prefix + "72",
                        prefix + "99",
                        prefix + "-1",
                        prefix + "100",
                        prefix + "1/2",
                        FleetBadge.PREFIX + "10",
                        FleetBadge.PREFIX + UUID.randomUUID() + "/2"))
            assertEquals(-1, FleetBadge.buttonNumber(prefix, path));
        assertEquals(-1, FleetBadge.buttonNumber("", "1"));
    }

    @Test
    void editorSupportsAllPixelsUndoPickEraseAndCustomColorsWithoutChat() {
        var badge = new FleetBadge(crew(UUID.randomUUID(), 4, 0, 50, ""));
        assertEquals("rgb", badge.update("색", "not a color"));
        assertEquals("pixel", badge.update("칸", "65"));
        assertEquals("no_undo", badge.update("되돌리기", ""));
        assertEquals("", badge.update("색", "12 255 2"));
        for (int i = 1; i <= 64; i++) assertEquals("", badge.update("칸", Integer.toString(i)));
        assertEquals("0CFF02".repeat(64), badge.grid);
        badge.update("지우개", "");
        badge.update("칸", "1");
        assertTrue(badge.grid.startsWith(FleetBadge.EMPTY));
        badge.update("추출", "");
        badge.update("칸", "64");
        assertEquals("0CFF02", badge.ink);
        assertFalse(badge.pick);
        badge.update("칸", "1");
        assertEquals("0CFF02".repeat(64), badge.grid);
        badge.update("초기화", "");
        assertEquals(FleetBadge.EMPTY.repeat(64), badge.grid);
        badge.update("되돌리기", "");
        assertEquals("0CFF02".repeat(64), badge.grid);
    }
}
