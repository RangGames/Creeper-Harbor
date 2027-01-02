package wiki.creeper.harbor.npc.dialog.present;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.Dialogs;

class DialogueLayoutTest {
    @Test
    void activeHintsStayCenteredWithoutPageNumbers() {
        var d = layout("첫째\n둘째\n셋째", 1);
        d.sequence(0, "휠로 이전");
        assertHints(d, false, "대화 이어가기", "닫기");
        assertFalse(d.backward());
        assertTrue(d.forward());
        assertHints(d, false, "휠로 이전", "선택0", "닫기");
        assertTrue(d.backward());
        d.sequence(1, "휠로 이전");
        assertHints(d, false, "휠로 이전", "대화 이어가기", "닫기");
        var last = layout("끝", 3);
        last.sequence(2, "휠로 이전");
        assertHints(last, true, "휠로 선택", "선택 확정", "닫기");
        assertTrue(last.rotate(-1));
        assertEquals(2, last.index());
        assertTrue(layout("말풍선", 0).hints(false, false).isEmpty());
    }

    private static void assertHints(DialogueLayout d, boolean menu, String... expected) {
        var hints = d.hints(menu, menu);
        assertEquals(List.of(expected), hints.stream().map(DialogueLayout.Hint::label).toList());
        assertEquals(-hints.getFirst().left(), hints.getLast().right(), .125f);
        for (int i = 1; i < hints.size(); i++)
            assertEquals(12f, hints.get(i).left() - hints.get(i - 1).right());
        var text = DialogueLayout.plain(d.render());
        assertFalse(text.contains(" / "));
        for (String label : expected) assertTrue(text.contains(label));
    }

    @Test
    void onlyDecoratedVoyageMessagesLoseTheirTwoSpaceNameTag() {
        assertEquals(
                "이쪽이야!\n가까이 오면 나를 \ueba1 눌러 봐.",
                Presenters.stripSpeaker(
                        "석주", "\ue000\ue001석주  이쪽이야!\n\ue000\ue001가까이 오면 나를 \ueba1 눌러 봐."));
        assertEquals("여기예요!", Presenters.stripSpeaker("레오", "\ue000\ue001레오  여기예요!"));
        assertEquals("레오  여기예요!", Presenters.stripSpeaker("레오", "레오  여기예요!"));
        assertEquals("한솔 아저씨가 왔어요.", Presenters.stripSpeaker("한솔", "\ue000\ue001한솔 아저씨가 왔어요."));
    }

    private static DialogueLayout layout(String body, int count) {
        return layout(body, count, false);
    }

    private static DialogueLayout layout(String body, int count, boolean high) {
        return new DialogueLayout(
                "항구장",
                "",
                Component.text("한솔"),
                Component.text(body),
                IntStream.range(0, count)
                        .mapToObj(
                                i ->
                                        new Dialogs.Choice(
                                                Component.text("선택" + i), Component.empty()))
                        .toList(),
                "대화 이어가기",
                "휠로 선택",
                "닫기",
                "선택 확정",
                false,
                high);
    }

    @Test
    void closeOnlyOnFinalPageAndCommandsKeepParticlesWhite() {
        var d = layout("첫 줄\n둘째 줄\n마지막", 1);
        d.sequence(0, "휠로 이전");
        d.prepare(true, label -> false);
        assertFalse(d.dismissOnly());
        assertHints(d, false, "대화 이어가기", "닫기");
        assertTrue(d.forward());
        assertTrue(d.dismissOnly());
        assertHints(d, false, "휠로 이전", "닫기");
        assertEquals(0xeba3, d.hints(false, false).getLast().icon());
        var only = layout("끝", 1);
        only.prepare(true, label -> false);
        assertHints(only, false, "닫기");
        String line = "/미끼로 /우편함도 1/3 https://abc";
        var speech = layout(line, 1);
        speech.prepare(false, java.util.Set.of("미끼", "우편함", "abc")::contains);
        for (int split = 1; split <= line.length(); split++) {
            var visible =
                    speech.visibleText(
                            line, split, net.kyori.adventure.key.Key.key("harbor:speech/row98"));
            StringBuilder sky = new StringBuilder();
            for (var child : visible.children()) {
                if (net.kyori.adventure.text.format.TextColor.color(0x75D8FF).equals(child.color()))
                    sky.append(DialogueLayout.plain(child));
            }
            assertEquals(
                    line.substring(0, Math.min(3, split))
                            + (split > 5 ? line.substring(5, Math.min(9, split)) : ""),
                    sky.toString());
        }
    }

    @Test
    void cannotAcceptBeforeReadingAllPages() {
        var d = layout("첫 장\n둘째 줄\n마지막 줄", 2);
        assertEquals(2, d.pages());
        assertFalse(d.rotate(1));
        assertFalse(DialogueLayout.plain(d.render()).contains("선택0"));
        assertTrue(d.forward());
        assertFalse(d.forward());
        assertTrue(d.rotate(-1));
        assertEquals(1, d.index());
        assertTrue(d.completeText());
        String text = DialogueLayout.plain(d.render());
        assertTrue(text.contains("마지막 줄"));
        assertTrue(text.contains("휠로 선택"));
        assertTrue(text.contains("선택 확정"));
    }

    @Test
    void wrapsLongWordsAndMouseHints() {
        var text = "한솔".repeat(120) + "\ueba0\ueba1";
        var lines = DialogueLayout.wrap(text, 262);
        assertEquals(text, String.join("", lines));
        assertTrue(lines.stream().allMatch(s -> DialogueLayout.width(s, 8) <= 262));
    }

    @Test
    void sideMenuScrollsAcrossAllOptions() {
        var d = layout("", 17);
        assertTrue(d.rotate(-1));
        assertEquals(16, d.index());
        String text = DialogueLayout.plain(d.render());
        assertTrue(text.contains("선택16"));
        assertFalse(text.contains("선택0"));
        assertFalse(text.contains("17 / 17"));
        assertTrue(d.rotate(1));
        assertEquals(0, d.index());
    }

    @Test
    void allChoicesUseOneSideMenuAndSingleChoiceNeedsNoWheel() {
        var d = layout("무슨 일인가?", 3);
        String text = MiniMessage.miniMessage().serialize(d.render());
        assertTrue(text.contains("speech/row60"));
        assertTrue(text.contains("speech/row86"));
        assertTrue(text.contains("speech/row120"));
        assertTrue(text.contains("\ue123"));
        assertTrue(DialogueLayout.plain(layout("대답", 4).render()).contains("\ue124"));
        assertFalse(DialogueLayout.plain(layout("대답", 1).render()).contains("\ueba2"));
    }

    @Test
    void fixedControlsAndNoRepeatedChoice() {
        for (int count : new int[] {2, 3, 6, 17}) {
            String text = DialogueLayout.plain(layout("말", count).render());
            assertEquals(text.indexOf("선택0"), text.lastIndexOf("선택0"));
            assertTrue(text.contains("선택0"));
            assertTrue(text.contains("\ueba4"));
            assertTrue(text.contains("\ueba2"));
            assertTrue(text.contains("\ueba3"));
        }
    }

    @Test
    void visibleNumbersMapToActionsAtEveryScrollPosition() {
        for (int count : new int[] {1, 2, 5, 6, 7, 17}) {
            var d = layout("말", count);
            for (int cursor = 0; cursor < count; cursor++) {
                assertTrue(d.numbered());
                String text = DialogueLayout.plain(d.render());
                int visible = Math.min(6, count);
                int start = Math.max(0, Math.min(cursor - 2, count - 6));
                assertEquals(
                        visible, text.chars().filter(cp -> cp >= 0xe160 && cp < 0xe184).count());
                for (int i = 0; i < visible; i++) {
                    assertEquals(start + i, d.choiceAt(i));
                    assertTrue(
                            text.contains(Character.toString(0xe160 + (6 - visible + i) * 6 + i)));
                }
                assertEquals(-1, d.choiceAt(-1));
                assertEquals(-1, d.choiceAt(visible));
                assertEquals(-1, d.choiceAt(8));
                d.rotate(1);
            }
        }
    }

    @Test
    void onlyVisibleActionsAreNumberedAndBlinkDoesNotAdvanceTextOrSound() {
        var d = layout("하나\n둘\n셋", 1);
        assertEquals(-1, d.choiceAt(0));
        assertFalse(d.numbered());
        assertTrue(d.takePitch() > 0);
        assertNotEquals(d.render(), d.render(true));
        assertEquals(DialogueLayout.plain(d.render()), DialogueLayout.plain(d.render(true)));
        assertEquals(0f, d.takePitch());
        assertTrue(d.typing());
        assertTrue(d.forward());
        assertEquals(0, d.choiceAt(0));
        d.prepare(true, s -> false);
        assertEquals(-1, d.choiceAt(0));
        assertFalse(d.numbered());
        assertFalse(layout("", 0).numbered());
    }

    @Test
    void pointerFollowsHighlightedRowThroughScrollAndWrap() {
        var d = layout("말", 8);
        for (int row : new int[] {1, 2, 3, 3, 3, 4, 5, 6, 1}) {
            String text = DialogueLayout.plain(d.render());
            assertTrue(text.contains(Character.toString(0xe130 + row)));
            assertTrue(text.contains(Character.toString(0xe140 + row)));
            assertEquals(1L, text.chars().filter(c -> c >= 0xe141 && c <= 0xe146).count());
            assertTrue(d.rotate(1));
        }
    }

    private static String visible(DialogueLayout d) {
        // The menu uses the opposite shift in separate layers. Only a speech row hides a suffix.
        return d.render().children().stream()
                .map(DialogueLayout::plain)
                .map(row -> row.replaceAll(DialogueLayout.HIDE + ".*?" + DialogueLayout.RETURN, ""))
                .collect(java.util.stream.Collectors.joining());
    }

    @Test
    void everyFrameReservesIdenticalGlyphsForBothLines() {
        var d = layout("등대가 다시 켜졌네. 형님과 함께\n보는 불빛이라니, 꿈만 같군.", 4);
        String fixed = null;
        do {
            String text =
                    DialogueLayout.plain(d.render())
                            .replace(DialogueLayout.HIDE, "")
                            .replace(DialogueLayout.RETURN, "");
            if (fixed == null) fixed = text;
            assertEquals(fixed, text);
        } while (d.revealNext());
        assertTrue(visible(d).contains("꿈만 같군."));
    }

    @Test
    void typeBothLinesInOrderAndSkipOnlyTheCurrentPage() {
        var d = layout("등대\n바다\n마을", 2);
        assertTrue(d.typing());
        assertTrue(visible(d).contains("등"));
        assertFalse(visible(d).contains("등대"));
        assertTrue(d.revealNext());
        String first = visible(d);
        assertTrue(first.contains("등대"));
        assertFalse(first.contains("바"));
        assertTrue(d.revealNext());
        assertTrue(visible(d).contains("바"));
        assertTrue(d.completeText());
        assertTrue(visible(d).contains("바다"));
        assertFalse(d.last());
        assertFalse(d.completeText());
        assertTrue(d.forward());
        assertTrue(d.typing());
        assertTrue(d.rotate(1));
        assertTrue(d.completeText());
        assertEquals(1, d.index());
        assertFalse(d.revealNext());
        assertTrue(visible(d).contains("마을"));
    }

    @Test
    void singleCodePointAndEmptyMenusAreAlreadyComplete() {
        assertFalse(layout("", 3).completeText());
        assertFalse(layout("한", 1).typing());
        var d = layout("🌊물", 1);
        assertTrue(visible(d).contains("🌊"));
        assertTrue(d.revealNext());
        assertFalse(d.typing());
    }

    @Test
    void onlyNewSpokenCharactersHaveSound() {
        for (boolean high : new boolean[] {false, true}) {
            var d = layout("한 솔!\n항구\n등대", 3, high);
            float factor = high ? 1.27f : 1;
            float first = d.takePitch();
            assertTrue(first >= .99f * factor && first <= 1.13f * factor);
            assertFalse(d.rotate(1));
            assertEquals(0f, d.takePitch());
            assertTrue(d.revealNext());
            assertEquals(0f, d.takePitch());
            assertTrue(d.revealNext());
            float second = d.takePitch();
            assertTrue(second >= 1.15f * factor && second <= 1.31f * factor);
            assertTrue(d.revealNext());
            assertEquals(0f, d.takePitch());
            assertTrue(d.revealNext());
            assertTrue(d.takePitch() > 0);
            assertTrue(d.completeText());
            assertEquals(0f, d.takePitch());
            assertTrue(d.forward());
            assertTrue(d.takePitch() > 0);
            assertTrue(d.rotate(1));
            assertEquals(0f, d.takePitch());
            assertTrue(d.completeText());
            assertEquals(0f, d.takePitch());
        }
        assertEquals(0f, layout("", 2).takePitch());
    }

    @Test
    void completedQuestUsesAvailableFontSymbols() {
        var d = layout("목표\n✔ 고급 이상 1마리 낚기 (1/1)", 1);
        d.completeText();
        assertTrue(visible(d).contains("✓ 고급 이상 1마리 낚기 (1/1)"));
        assertEquals("▶—★", DialogueLayout.plain(Component.text("▸─✦")));
    }

    @Test
    void packFontAdvancesIncludeFractionalPixels() {
        assertEquals(6.875f, DialogueLayout.width("한", 8));
        assertEquals(7.75f, DialogueLayout.width("솔", 9));
        assertEquals(1.75f, DialogueLayout.width(" ", 8));
        assertEquals(76.25f, DialogueLayout.width("어떤 의뢰를 확인하겠나?", 8));
        assertEquals(185f, DialogueLayout.width("등대가 다시 켜졌네. 형님과 함께 보는 불빛이라니, 꿈만 같군.", 8));
    }

    @Test
    void formsReturnToTheSameOrigin() {
        for (var d :
                java.util.List.of(
                        layout("어떤 의뢰를 확인하겠나?", 2),
                        layout("등대가 다시 켜졌네. 형님과 함께 보는 불빛이라니, 꿈만 같군.", 4),
                        layout("첫 줄부터 부탁하네", 1),
                        layout("목표\n✔ 고급 이상 1마리 낚기 (1/1)", 1),
                        layout("한솔", 17))) {
            do {
                float pen = 0;
                int shifts = 0;
                int rows =
                        DialogueLayout.plain(d.render())
                                .codePoints()
                                .filter(cp -> cp >= 0xe121 && cp <= 0xe127)
                                .map(cp -> cp - 0xe120)
                                .findFirst()
                                .orElse(0);
                float menuPen = -8192f - 128f * (rows - 1);
                for (var layer : d.render().children()) {
                    float left = pen;
                    for (var part :
                            layer.iterable(
                                    net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST)) {
                        if (!(part instanceof net.kyori.adventure.text.TextComponent text)
                                || text.content().isEmpty()) continue;
                        var font = java.util.Objects.requireNonNull(part.font()).value();
                        if (font.startsWith("speech/row")) {
                            pen +=
                                    DialogueLayout.width(
                                            text.content(),
                                            font.endsWith("120") ? 7 : font.endsWith("60") ? 9 : 8);
                            continue;
                        }
                        for (int cp : text.content().codePoints().toArray()) {
                            if (cp == 0xeba4 || cp == 0xeba3 || cp == 0xeba2) {
                                boolean many = rows > 1;
                                assertEquals(
                                        d.hints(many, rows > 0).stream()
                                                .filter(h -> h.icon() == cp)
                                                .findFirst()
                                                .orElseThrow()
                                                .left(),
                                        pen);
                            }
                            if (cp == 0xe101) assertEquals(-30f, pen);
                            pen += advance(cp);
                        }
                    }
                    String layerText = DialogueLayout.plain(layer);
                    if (layerText.startsWith(DialogueLayout.RETURN)) {
                        assertEquals(0f, left);
                        assertEquals(menuPen, pen);
                        shifts++;
                    } else if (layerText.startsWith(DialogueLayout.HIDE)) {
                        assertEquals(menuPen, left);
                        assertEquals(0f, pen);
                        shifts++;
                    } else {
                        assertEquals(left, pen);
                    }
                }
                assertEquals(rows == 0 ? 0 : 4, shifts);
                assertEquals(0f, pen);
            } while (d.revealNext());
        }
    }

    private static float advance(int cp) {
        if (cp >= 0xe200 && cp <= 0xe219) {
            if (cp == 0xe20f) return .5f;
            return (cp >= 0xe210 ? -1 : 1) * (1 << (cp & 15));
        }
        if (cp == 0xe21f) return -.5f;
        if (cp >= 0xe151 && cp <= 0xe153) return (cp - 0xe150) / 8f;
        if (cp >= 0xe121 && cp <= 0xe136) return 121;
        if (cp >= 0xe141 && cp <= 0xe146) return 4;
        if (cp >= 0xe160 && cp < 0xe184) return 9;
        return switch (cp) {
            case 0xe100, 0xe110 -> 253;
            case 0xe101 -> 61;
            case 0xe111 -> 97;
            case 0xeba2, 0xeba4 -> 8;
            case 0xeba3 -> 9;
            default -> throw new AssertionError(Integer.toHexString(cp));
        };
    }

    @Test
    void fullSelectedAnswerAndItsNoteRemainReadableWithoutChangingTheSelection() {
        String label = "이쪽에 오래 떠 있던 배가 있었다고 들었어요. ".repeat(6).strip();
        String tip = "아직 펼치지 못한 등대지기의 항해 일지입니다. ".repeat(3).strip();
        var d =
                new DialogueLayout(
                        "안내원",
                        "",
                        Component.text("레오"),
                        Component.text("어디?"),
                        java.util.List.of(
                                new Dialogs.Choice(Component.text(label), Component.text(tip)),
                                new Dialogs.Choice(Component.text("다음에"), Component.empty())),
                        "계속",
                        "선택",
                        "닫기",
                        "확인",
                        false,
                        false);
        assertFalse(d.nextNote());
        assertTrue(d.completeText());
        var combined = new StringBuilder();
        int parts = DialogueLayout.wrap(label, 262).size() + DialogueLayout.wrap(tip, 262).size();
        String first = d.note();
        for (int i = 0; i < parts; i++) {
            assertTrue(DialogueLayout.width(d.note(), 8) <= 262);
            assertTrue(DialogueLayout.plain(d.render()).contains(d.note()));
            combined.append(d.note());
            assertTrue(d.nextNote());
            assertEquals(0, d.index());
        }
        assertEquals((label + tip).replace(" ", ""), combined.toString().replace(" ", ""));
        assertEquals(first, d.note());
        assertTrue(d.rotate(1));
        assertEquals("", d.note());
        assertFalse(d.nextNote());
        assertTrue(d.rotate(-1));
        assertEquals(first, d.note());
    }

    @Test
    void stripsOnlySpeakerHeaders() {
        assertEquals("한솔 아저씨가 왔어요.", Presenters.stripSpeaker("한솔", "한솔 아저씨가 왔어요."));
        assertEquals("정말 왔구나.", Presenters.stripSpeaker("한솔", "한솔 » 정말 왔구나."));
    }
}
