package wiki.creeper.harbor.core.command;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.HelpBook;

class HelpMenuTest {
    private final HelpBook.Entry invite =
            new HelpBook.Entry("파티 초대 <닉네임>", "<aqua>다른 서버의 친구 초대", false);
    private final HelpBook.Entry info = new HelpBook.Entry("파티", "파티원 위치와 역할", true);
    private final HelpBook.Entry hidden = new HelpBook.Entry("관리자", "파티원 관리", true);
    private final HelpBook book =
            new HelpBook(
                    List.of(
                            new HelpBook.Section("파티", List.of(invite, hidden, info)),
                            new HelpBook.Section("권한 필요", List.of(hidden))));

    @Test
    void searchUsesOnlyTheVisibleCommandsAndIgnoresTagsSpacesAndLeadingSlash() {
        var allowed = HelpMenu.visible(book, "파티"::equals);
        assertEquals(List.of(new HelpBook.Section("파티", List.of(invite, info))), allowed);
        assertEquals(List.of(invite), HelpMenu.search(allowed, "/파티초대"));
        assertEquals(List.of(invite), HelpMenu.search(allowed, "다른서버"));
        assertEquals(List.of(info), HelpMenu.search(allowed, "역할"));
        assertTrue(HelpMenu.search(allowed, "aqua").isEmpty());
        assertTrue(HelpMenu.search(allowed, "관리").isEmpty());
        assertTrue(HelpMenu.search(allowed, " / ").isEmpty());
        assertTrue(HelpMenu.visible(book, _ -> false).isEmpty());
    }

    @Test
    void knownActionsGoThroughTheirExistingPickersAndRoomConfirmations() {
        assertEquals("파티 초대", HelpMenu.shortcut(invite).orElseThrow());
        assertEquals(
                "파티 메뉴 나가기",
                HelpMenu.shortcut(new HelpBook.Entry("파티 나가기", "leave", true)).orElseThrow());
        assertTrue(HelpMenu.shortcut(hidden).isEmpty());
        assertEquals("/파티 초대", HelpMenu.label(invite));
        assertEquals("/기록 <어종>", HelpMenu.label(new HelpBook.Entry("기록 <어종>", "", false)));
        for (var command : List.of("선물", "닉네임", "보스 기록", "스킬 투자", "칭찬")) {
            var entry = new HelpBook.Entry(command + " <대상>", "", false);
            assertEquals(command, HelpMenu.shortcut(entry).orElseThrow());
            assertEquals("/" + command, HelpMenu.label(entry));
        }
        assertEquals(
                "직업 목록",
                HelpMenu.shortcut(new HelpBook.Entry("직업 정보 <계열>", "", false)).orElseThrow());
        assertEquals(
                "파티 메뉴 해산", HelpMenu.shortcut(new HelpBook.Entry("파티 해산", "", true)).orElseThrow());
    }

    @Test
    void exactCommandsAndTheirActionsPrecedeIncidentalMentions() {
        var text = new HelpBook.Entry("선단 원정대", "원정 파티 찾기", true);
        var other = new HelpBook.Entry("내 파티", "", true);
        var role = new HelpBook.Entry("파티 역할", "배정", true);
        var entries = List.of(new HelpBook.Section("", List.of(text, other, invite, role, info)));
        assertEquals(List.of(info, invite, role, other, text), HelpMenu.search(entries, " /파 티 "));
        assertEquals(List.of(invite), HelpMenu.search(entries, "파티 초대"));
    }

    @Test
    void inputAppendsOnlyToTheServerProvidedPrefix() {
        assertEquals("파티 초대 SeaWind", HelpMenu.command(invite, "  SeaWind ").orElseThrow());
        assertTrue(HelpMenu.command(info, "해산").isEmpty());
        assertTrue(HelpMenu.command(invite, " ").isEmpty());
        assertTrue(HelpMenu.command(invite, "ok\n/파티 해산").isEmpty());
        assertTrue(HelpMenu.command(invite, "x".repeat(256)).isEmpty());
        assertEquals(
                "선물 SeaWind 산호 낚싯대",
                HelpMenu.command(new HelpBook.Entry("선물 <플레이어> <상품명>", "", false), "SeaWind 산호 낚싯대")
                        .orElseThrow());
    }
}
