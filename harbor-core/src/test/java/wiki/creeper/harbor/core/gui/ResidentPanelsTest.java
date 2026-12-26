package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class ResidentPanelsTest {
    private record Tile(String style, int x, int y, int width) {}

    private record Label(int x, int y, int color) {}

    private static final class Sample extends PanelCanvas {
        final BitSet selected = new BitSet();
        final BitSet covered = new BitSet();
        final Map<Integer, String> captions = new HashMap<>();
        final Map<String, Label> labels = new HashMap<>();
        final List<Tile> tiles = new ArrayList<>();

        Sample(InventoryPage page, String heading) {
            super(page, null, new ItemStack[54], Component.text(heading));
        }

        @Override
        boolean has(int slot) {
            if (slot < bottom) {
                if (page == InventoryPage.RESIDENTS && slot != 22 && slot % 9 != 0) return false;
                if (page == InventoryPage.RESIDENT_PROFILE && slot != 0 && slot % 9 != 4)
                    return false;
            }
            return captions.containsKey(slot);
        }

        @Override
        String value(int index, String fallback) {
            return captions.getOrDefault(index, fallback);
        }

        @Override
        boolean selected(int slot) {
            return selected.get(slot);
        }

        @Override
        void cover(int slot, int left, int top, int width, int height) {
            covered.set(slot);
            super.cover(slot, left, top, width, height);
        }

        @Override
        void cell(int slot) {
            fail("Unexpected backing cell at " + slot);
        }

        @Override
        void tile(String style, int x, int y, int width, int height) {
            assertEquals(16, height);
            tiles.add(new Tile(style, x, y, width));
            super.tile(style, x, y, width, height);
        }

        @Override
        void text(int x, int y, int max, String value, int color) {
            labels.put(value, new Label(x, y, color));
            super.text(x, y, max, value, color);
        }
    }

    @Test
    void fiveRowsLeavePortraitsVisibleAndSelectOnlyTheCurrentFilter() {
        for (int active : List.of(47, 49, 51)) {
            var c = new Sample(InventoryPage.RESIDENTS, "주민 수첩  ·  1/9");
            for (int i = 0; i < 5; i++) {
                c.captions.put(9 * i, "이름" + i);
                c.captions.put(9 * i + 1, "단계" + i);
                c.captions.put(9 * i + 2, "선물" + i);
            }
            c.captions.putAll(Map.of(47, "전체", 49, "선물", 51, "근처", 53, "▶"));
            c.selected.set(active);
            c.selected.set(18);
            var result = InventoryPanels.render(c);
            assertEquals(new Label(88, 9, PanelCanvas.PAPER), c.labels.get(c.title));
            for (int i = 0; i < 5; i++) {
                int y = 31 + 18 * i;
                assertEquals(new Tile("card", 8, y - 8, 160), c.tiles.get(i));
                assertEquals(new Label(45, y, PanelCanvas.INK), c.labels.get("이름" + i));
                assertEquals(new Label(89, y, PanelCanvas.TEAL), c.labels.get("단계" + i));
                assertEquals(
                        new Label(140, y, i == 2 ? 0xc93a59 : 0x975633), c.labels.get("선물" + i));
                assertFalse(c.covered.get(i * 9));
            }
            assertEquals(9, c.tiles.size());
            for (int slot : List.of(47, 49, 51)) {
                assertTrue(
                        c.tiles.contains(
                                new Tile(
                                        slot == active ? "a" : "b",
                                        PanelCanvas.x(slot) - 17,
                                        113,
                                        34)));
            }
            assertTrue(c.tiles.contains(new Tile("b", 152, 113, 16)));
            assertText(result, "선물2", 66, 0xc93a59);
            assertText(result, "전체", 121, PanelCanvas.PAPER);
        }
    }

    @Test
    void emptyFilterDoesNotCreatePortraitsOrPageButtons() {
        var c = new Sample(InventoryPage.RESIDENTS, "주민 수첩");
        c.captions.put(22, "근처에 주민이 없어요");
        c.captions.put(49, "선물");
        c.selected.set(49);
        var result = InventoryPanels.render(c);
        assertEquals(List.of(new Tile("card", 8, 59, 160), new Tile("a", 71, 113, 34)), c.tiles);
        assertText(result, "근처에 주민이 없어요", 66, PanelCanvas.INK);
    }

    @Test
    void profileShowsOnlySuppliedGiftNamesAndPreservesTheThreeFooterActions() {
        var c = new Sample(InventoryPage.RESIDENT_PROFILE, "항구장 한솔  ·  단짝");
        c.captions.put(0, "호감도  624 / 1,000");
        c.captions.put(1, "다음  신뢰");
        c.captions.put(13, "오늘 인사 완료   ·   선물 완료");
        c.captions.put(22, "아주 좋아함");
        c.captions.put(23, "등대 갈치 · ???");
        c.captions.put(31, "좋아함");
        c.captions.put(32, "아직 모름");
        c.captions.put(40, "싫어함");
        c.captions.put(41, "아직 모름");
        c.captions.putAll(Map.of(46, "목록", 49, "길찾기", 52, "이야기"));
        c.selected.set(22);
        var result = InventoryPanels.render(c);
        assertFalse(c.covered.get(0));
        assertEquals(
                List.of(
                        new Tile("card", 8, 23, 160),
                        new Tile("d", 8, 41, 160),
                        new Tile("card", 8, 59, 160),
                        new Tile("card", 8, 77, 160),
                        new Tile("card", 8, 95, 160),
                        new Tile("b", 9, 113, 50),
                        new Tile("a", 63, 113, 50),
                        new Tile("d", 117, 113, 50)),
                c.tiles);
        assertEquals(new Label(65, 31, 0xc93a59), c.labels.get("호감도  624 / 1,000"));
        assertEquals(new Label(140, 31, PanelCanvas.TEAL), c.labels.get("다음  신뢰"));
        assertEquals(new Label(32, 67, 0xc93a59), c.labels.get("아주 좋아함"));
        assertEquals(new Label(108, 67, PanelCanvas.INK), c.labels.get("등대 갈치 · ???"));
        assertText(result, "아직 모름", 85, 0x975633);
        assertText(result, "싫어함", 103, 0xa33140);
        assertText(result, c.title, 9, PanelCanvas.PAPER);
    }

    private static void assertText(Component result, String value, int line, int color) {
        for (var part : result.iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (part instanceof TextComponent t
                    && value.equals(t.content())
                    && Key.key("harbor", "inventory/text_" + line).equals(t.font())) {
                assertEquals(TextColor.color(color), t.color());
                return;
            }
        }
        fail("Missing label " + value + " on line " + line);
    }
}
