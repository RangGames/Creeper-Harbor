package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.BitSet;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.core.fx.FxSettings;

class InventoryPanelsTest {
    private static final int[] ROWS = {
        3, 3, 6, 6, 5, 6, 6, 6, 6, 6, 6, 6, 4, 4, 5, 5, 6, 3, 6, 6, 6, 6, 6, 3, 6, 5, 4, 4, 5, 2, 6,
        6, 6, 6, 6, 4, 6, 6, 6, 6, 6, 4, 3, 3, 6, 5, 5, 2, 4, 6, 6, 6, 4, 5, 6, 6, 6, 6, 3, 4, 3, 6,
        3, 3, 2, 4, 6, 6, 6, 4, 3, 6
    };

    private static final class Sample extends PanelCanvas {
        final BitSet slots = new BitSet();
        final BitSet selections = new BitSet();
        final BitSet highlights = new BitSet();

        @Override
        void btn(int s, int w, String style, String caption) {
            if (has(s) && style.equals("a")) highlights.set(s);
            super.btn(s, w, style, caption);
        }

        Sample(InventoryPage page) {
            super(
                    page,
                    null,
                    new ItemStack
                            [9 * ROWS[java.util.List.of(InventoryPage.values()).indexOf(page)]],
                    Component.text("Preview"));
        }

        @Override
        boolean has(int s) {
            return s >= 0 && s < size && slots.get(s);
        }

        @Override
        String name(int s) {
            return has(s) ? "Test" : "";
        }

        @Override
        String lore(int s, int line) {
            return name(s);
        }

        @Override
        Material type(int s) {
            return Material.AIR;
        }

        @Override
        boolean selected(int s) {
            return selections.get(s);
        }

        @Override
        String label(String key) {
            return key;
        }

        @Override
        String value(int index, String fallback) {
            return index == 2 ? "64" : fallback;
        }
    }

    @Test
    void badgeNamesShareCompactTypeAndStayInsideTheInset() {
        var sample = new Sample(InventoryPage.DAILY);
        sample.slots.set(20, 27);
        sample.badge(20, 68, 34, "cod", "은멸치 잡이", false);
        sample.badge(22, 52, 34, "name_tag", "도토리", false);
        sample.badge(23, 52, 34, "name_tag", "LongPlayerName123", false);
        sample.badge(24, 68, 34, "salmon", "우럭 납품", false);
        sample.badge(25, 68, 34, "quick_fish", "고등어 떼", true);
        sample.btn(26, 32, "a", "목록");
        var labels = new java.util.HashMap<String, Key>();
        for (var node : sample.finish("").iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (node instanceof TextComponent t
                    && t.font() != null
                    && t.font().value().startsWith("inventory/")) {
                labels.put(t.content(), t.font());
            }
        }
        assertEquals(Key.key("harbor:inventory/compact_94"), labels.get("은멸치 잡이"));
        assertEquals(Key.key("harbor:inventory/compact_94"), labels.get("우럭 납품"));
        assertEquals(Key.key("harbor:inventory/compact_94"), labels.get("고등어 떼"));
        assertEquals(Key.key("harbor:inventory/compact_78"), labels.get("도토리"));
        assertEquals(Key.key("harbor:inventory/text_66"), labels.get("목록"));
        assertTrue(labels.keySet().stream().anyMatch(s -> s.endsWith("…")));
    }

    @Test
    void onlyTheSelectedTabIsHighlighted() {
        for (var page :
                new InventoryPage[] {
                    InventoryPage.QUESTS, InventoryPage.RECORD, InventoryPage.RANKING
                }) {
            for (int i = 3; i <= 5; i++) {
                var sample = new Sample(page);
                sample.slots.set(3, 6);
                sample.selections.set(i);
                InventoryPanels.render(sample);
                assertEquals(sample.selections, sample.highlights, page.name());
            }
        }
        for (var page : new InventoryPage[] {InventoryPage.CATCH, InventoryPage.CAST}) {
            var sample = new Sample(page);
            sample.slots.set(2, 7);
            InventoryPanels.render(sample);
            assertEquals(1, sample.highlights.cardinality());
            assertTrue(sample.highlights.get(page == InventoryPage.CATCH ? 2 : 4));
        }
    }

    @Test
    void offHidesAllShaderSwitchesAndPreservesTheSavedOptions() {
        for (var excluded : FxOption.values()) {
            var saved = FxSettings.DEFAULT.toggle(excluded);
            var off = saved.withIntensity(0);
            var disabled = SettingsMenu.shader(off, FxSettings.Preset.OFF, 0);
            assertTrue(disabled.indexOf(0xe123) >= 0);
            var enabled = SettingsMenu.shader(off.withIntensity(2), null, 0);
            for (var option : FxOption.values()) {
                int glyph = 0xe124 + java.util.List.of(FxOption.values()).indexOf(option);
                assertEquals(-1, disabled.indexOf(glyph));
                assertEquals(option != excluded, enabled.indexOf(glyph) >= 0);
            }
        }
    }

    @Test
    void soundSwitchesShowOnlyAudibleChannels() {
        for (int mask = 0; mask < 8; mask++) {
            var state = new SoundPreferences(mask);
            assertEquals((mask & 1) == 0 ? mask : 7, state.displayMuted());
            for (int bit : new int[] {1, 2, 4})
                assertEquals(state.audible(bit), (state.displayMuted() & bit) == 0);
            assertEquals(
                    mask, state.toggle(SoundPreferences.ALL).toggle(SoundPreferences.ALL).muted());
        }
    }

    @Test
    void allLayoutsHaveEveryRequiredGlyph() {
        assertEquals(78, InventoryPage.values().length + 6);
        for (var page : InventoryPage.values()) {
            for (int n : new int[] {0, 1, 3, 4, 6, 36, 54}) {
                var sample = new Sample(page);
                sample.slots.set(0, n);
                if (page == InventoryPage.REQUESTS || page == InventoryPage.BLOCKED) {
                    sample.slots.clear();
                    for (int i = 0; i < Math.min(4, n); i++)
                        sample.slots.set(MenuGrid.slot(i, n, 0, 5, 9));
                }
                assertDoesNotThrow(() -> InventoryPanels.render(sample), page.name());
            }
        }
    }

    @Test
    void choicesFitTheAvailableRows() {
        for (var page :
                new InventoryPage[] {
                    InventoryPage.DETAIL,
                    InventoryPage.ENCHANT,
                    InventoryPage.PET,
                    InventoryPage.AIRSHIP,
                    InventoryPage.WEEKLY,
                    InventoryPage.DAILY,
                    InventoryPage.COLLECT
                }) {
            for (int n = 1; n <= 14; n++) {
                var c = new Sample(page);
                c.slots.set(13);
                var layout = new ChoicePage(n, 0);
                for (int i = 0; i < layout.count(); i++)
                    c.slots.set(
                            layout.slot(i, page == InventoryPage.ENCHANT ? "ROD" : page.name()));
                if (n > ChoicePage.CAPACITY) {
                    c.slots.set(52);
                    c.slots.set(49);
                }
                assertDoesNotThrow(() -> InventoryPanels.render(c), page.name());
            }
        }
    }
}
