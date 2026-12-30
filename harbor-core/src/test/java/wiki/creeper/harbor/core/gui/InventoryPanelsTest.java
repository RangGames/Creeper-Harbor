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
        3, 3, 2, 4, 6, 6, 6, 4, 3, 6, 6, 6, 6
    };

    private static class Sample extends PanelCanvas {
        final BitSet slots = new BitSet();
        final BitSet cells = new BitSet();
        final BitSet iconHighlights = new BitSet();

        @Override
        void box(int slot, String style, int width) {
            if (has(slot) && style.equals("a")) iconHighlights.set(slot);
            super.box(slot, style, width);
        }

        @Override
        void cell(int slot) {
            cells.set(slot);
            super.cell(slot);
        }

        final BitSet selections = new BitSet();
        final BitSet highlights = new BitSet();

        @Override
        void btn(int s, int w, String style, String caption) {
            if (has(s) && style.equals("a")) highlights.set(s);
            super.btn(s, w, style, caption);
        }

        @Override
        void badge(int s, int top, int width, String icon, String label, boolean selected) {
            if (has(s) && selected) highlights.set(s);
            super.badge(s, top, width, icon, label, selected);
        }

        Sample(int rows) {
            super(InventoryPage.CATALOG, null, new ItemStack[rows * 9], Component.text("시안 점검"));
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
    void buttonsAndCardsShareTheStandardFaceAndStayInsideTheInset() {
        var sample = new Sample(InventoryPage.DAILY);
        sample.slots.set(19, 27);
        sample.badge(20, 68, 34, "cod", "은멸치 잡이", false);
        sample.badge(22, 52, 34, "name_tag", "도토리", false);
        sample.badge(23, 52, 34, "name_tag", "LongPlayerName123", false);
        sample.badge(24, 68, 34, "salmon", "우럭 납품", false);
        sample.badge(25, 68, 34, "quick_fish", "고등어 떼", true);
        sample.btn(26, 32, "a", "목록");
        sample.btn(19, 34, "sm", "지정 방문자");
        var labels = new java.util.HashMap<Key, String>();
        for (var node : sample.finish("").iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (node instanceof TextComponent t
                    && t.font() != null
                    && t.font().value().startsWith("inventory/")) {
                assertTrue(
                        t.font().value().startsWith("inventory/text_")
                                || t.font().value().startsWith("inventory/compact_"));
                labels.merge(t.font(), t.content(), String::concat);
            }
        }
        assertEquals("은멸치잡이우럭 납품고등어 떼", labels.get(Key.key("harbor:inventory/text_94")));
        assertEquals("목록지정방문자", labels.get(Key.key("harbor:inventory/text_66")));
        String players = labels.get(Key.key("harbor:inventory/text_78"));
        assertEquals("도토리", players);
        assertTrue(labels.get(Key.key("harbor:inventory/compact_78")).endsWith("…"));
    }

    @Test
    void captionsUseCompactBeforeTruncatingAndNeverSplitSurrogates() {
        var sample = new Sample(InventoryPage.DAILY);
        sample.slots.set(22);
        sample.badge(22, 52, 34, "name_tag", "ABC_Sea", false);
        sample.text(88, 94, 25, "다섯글자임", PanelCanvas.INK);
        var serializer =
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
        String text = serializer.serialize(sample.finish(""));
        assertTrue(text.contains("ABC_Sea"));
        assertTrue(text.contains("다섯글자임"));
        assertFalse(text.contains("…"));
        var face = wiki.creeper.harbor.core.api.InventoryText.Face.COMPACT;
        assertEquals("", wiki.creeper.harbor.core.api.InventoryText.fit(face, "A🐋B", 3));
        assertEquals("A…", wiki.creeper.harbor.core.api.InventoryText.fit(face, "A🐋B", 10));
    }

    @Test
    void questCardsKeepAllNineSlotsAndLeaveTheFooterSeparate() {
        for (int count = 0; count <= 5; count++) {
            var sample = new Sample(InventoryPage.QUESTS);
            if (count == 0) sample.slots.set(18);
            for (int row = 0; row < count; row++) sample.slots.set(row * 9, row * 9 + 9);
            sample.slots.set(47, 53);
            InventoryPanels.render(sample);
            assertEquals(6, sample.cells.cardinality());
            assertEquals(47, sample.cells.nextSetBit(0));
        }
    }

    @Test
    void passTabsFollowTheirActualClickSlots() {
        for (int active : new int[] {2, 4, 6}) {
            var c = new Sample(5);
            for (int slot : new int[] {2, 4, 6}) c.slots.set(slot);
            c.selections.set(active);
            c.finish(CatalogPanels.draw(c, "PassMenu#open"));
            assertEquals(c.selections, c.highlights);
        }
        var rewards =
                new Sample(6) {
                    @Override
                    String value(int index, String fallback) {
                        return index == 0 ? "rewards" : fallback;
                    }

                    @Override
                    void tile(String style, int left, int top, int width, int height) {
                        if (top == 23 && width == 34) {
                            int slot = (left - 8) / 18;
                            assertEquals(slot == 4 ? "a" : "card", style);
                            highlights.set(slot);
                        }
                        super.tile(style, left, top, width, height);
                    }
                };
        rewards.selections.set(4);
        rewards.finish(CatalogPanels.draw(rewards, "PassMenu#open"));
        assertEquals(3, rewards.highlights.cardinality());
    }

    @Test
    void questTrackerDoesNotChangeTheSelectedQuestTab() {
        for (int active = 47; active <= 49; active++) {
            var c = new Sample(InventoryPage.QUESTS);
            c.slots.set(47, 53);
            c.selections.set(active);
            c.selections.set(52);
            InventoryPanels.render(c);
            assertEquals(1, c.iconHighlights.cardinality());
            assertTrue(c.iconHighlights.get(active));
            assertTrue(c.cells.get(52));
        }
    }

    @Test
    void collectionAndShopKeepExactlyOneSelectedIconOnEmptyAndFullPages() {
        for (boolean shop : new boolean[] {false, true}) {
            int first = shop ? 47 : 0;
            int last = shop ? 50 : 7;
            for (int active = first; active <= last; active++) {
                int tab = active;
                for (boolean empty : new boolean[] {true, false}) {
                    var c =
                            new Sample(6) {
                                @Override
                                String value(int index, String fallback) {
                                    if (shop && index == tab) return "active";
                                    if (!shop && empty && index == 3) return "empty";
                                    return fallback;
                                }
                            };
                    c.slots.set(first, last + 1);
                    if (!empty) c.slots.set(9, 45);
                    if (!shop) c.selections.set(active);
                    c.finish(
                            CatalogPanels.draw(
                                    c, shop ? "ShopMenus#openShop" : "CollectionMenu#open"));
                    assertEquals(1, c.iconHighlights.cardinality());
                    assertTrue(c.iconHighlights.get(active));
                }
            }
        }
    }

    @Test
    void dockDirectoryDistinguishesSortFromSearch() {
        for (int active : new int[] {0, 1, 2, 3, 4, 6, 7, 8}) {
            var c = new Sample(6);
            c.slots.set(0, 9);
            c.selections.set(active);
            c.finish(CatalogPanels.draw(c, "DockDirectory$Browser#<init>"));
            assertEquals(c.selections, c.iconHighlights);
        }
    }

    @Test
    void recentCollectionDoesNotAlsoHighlightSort() {
        var c = new Sample(6);
        c.slots.set(47, 52);
        c.selections.set(50);
        c.finish(CatalogPanels.draw(c, "CollectionMenu#open"));
        assertEquals(c.selections, c.highlights);
    }

    @Test
    void onlyTheSelectedTabIsHighlighted() {
        for (var page : new InventoryPage[] {InventoryPage.RECORD, InventoryPage.RANKING}) {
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
    void milestonesOnlyHighlightReachedRewards() {
        for (int[] reached :
                new int[][] {
                    {}, {1, 10, 25}, {1, 2, 3, 4, 10, 11, 12, 13, 19, 20, 21, 22, 23, 24, 25}
                }) {
            var c =
                    new Sample(InventoryPage.MILESTONES) {
                        @Override
                        void box(int slot, String style, int width) {
                            if (has(slot) && style.equals("a")) highlights.set(slot);
                            super.box(slot, style, width);
                        }
                    };
            c.slots.set(0, 5);
            c.slots.set(9, 14);
            c.slots.set(18, 26);
            c.slots.set(27);
            var expected = new BitSet();
            for (int s : reached) expected.set(s);
            c.selections.or(expected);
            for (int s : new int[] {0, 9, 18, 26, 27}) c.selections.set(s);
            InventoryPanels.render(c);
            assertEquals(expected, c.highlights);
            for (int s : new int[] {1, 2, 3, 4, 10, 11, 12, 13, 19, 20, 21, 22, 23, 24, 25})
                assertEquals(!expected.get(s), c.cells.get(s));
        }
    }

    @Test
    void soundSwitchesShowOnlyAudibleChannels() {
        for (int mask = 0; mask < 16; mask++) {
            var state = new SoundPreferences(mask);
            assertEquals((mask & 1) == 0 ? mask : 15, state.displayMuted());
            for (int bit : new int[] {1, 2, 4, 8})
                assertEquals(state.audible(bit), (state.displayMuted() & bit) == 0);
            assertEquals(
                    mask, state.toggle(SoundPreferences.ALL).toggle(SoundPreferences.ALL).muted());
        }
    }

    @Test
    void allLayoutsHaveEveryRequiredGlyph() throws Exception {
        assertEquals(81, InventoryPage.values().length + 6);
        var fonts = new java.util.HashSet<String>();
        java.util.Map<String, Object> yaml =
                new org.yaml.snakeyaml.Yaml()
                        .load(
                                java.nio.file.Files.readString(
                                        java.nio.file.Path.of("../content/messages_ko.yml")));
        var messages = (java.util.Map<?, ?>) yaml.get("inventory_ui");
        var clipped = new java.util.TreeSet<String>();
        for (var page : InventoryPage.values()) {
            for (int n : new int[] {0, 1, 2, 3, 4, 6, 36, 54}) {
                var sample =
                        new Sample(page) {
                            @Override
                            String label(String key) {
                                var value = messages.get(key);
                                assertNotNull(value, key);
                                return value.toString().replaceAll("<[^>]*>", "");
                            }

                            @Override
                            String name(int slot) {
                                return has(slot) ? "바다" : "";
                            }
                        };
                sample.slots.set(0, n);
                if (page == InventoryPage.REQUESTS || page == InventoryPage.BLOCKED) {
                    sample.slots.clear();
                    for (int i = 0; i < Math.min(45, n); i++)
                        sample.slots.set(MenuGrid.slot(i, n, 0, 5, 9));
                }
                var rendered =
                        assertDoesNotThrow(() -> InventoryPanels.render(sample), page.name());
                for (var node : rendered.iterable(ComponentIteratorType.DEPTH_FIRST)) {
                    if (node instanceof TextComponent t
                            && t.font() != null
                            && t.font().value().startsWith("inventory/")) {
                        fonts.add(t.font().value());
                        if (t.content().endsWith("…"))
                            clipped.add(page + " " + t.font().value() + " " + t.content());
                    }
                }
            }
        }
        assertEquals(java.util.Set.of(), clipped);
        for (var key : fonts)
            assertNotNull(
                    getClass().getResource("/harbor-pack/assets/harbor/font/" + key + ".json"),
                    key);
    }

    @Test
    void everyRequestCardUsesTheSameHighlight() {
        for (var page :
                java.util.List.of(
                        InventoryPage.DAILY, InventoryPage.WEEKLY, InventoryPage.COLLECT)) {
            for (int count = 1; count <= ChoicePage.CAPACITY; count++) {
                var c = new Sample(page);
                var layout = new ChoicePage(count, 0);
                c.slots.set(13);
                for (int i = 0; i < count; i++) c.slots.set(layout.slot(i, page.name()));
                InventoryPanels.render(c);
                for (int i = 0; i < count; i++)
                    assertTrue(c.highlights.get(layout.slot(i, page.name())), page.name());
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

    @Test
    void dockShopHighlightsOneDepartmentAndReservesTheHeader() {
        for (int active : new int[] {0, 2, 4, 6}) {
            var sample =
                    new Sample(6) {
                        @Override
                        String value(int index, String fallback) {
                            return index == 1 ? "departments" : fallback;
                        }

                        @Override
                        void tile(String style, int left, int top, int width, int height) {
                            if (top == 23) {
                                int column = (left - 8) / 18;
                                assertEquals(column == active ? "a" : "b", style);
                                assertEquals(column == 6 ? 52 : 34, width);
                                highlights.set(column);
                            }
                            super.tile(style, left, top, width, height);
                        }
                    };
            for (int slot : new int[] {0, 2, 4, 6}) sample.slots.set(slot);
            sample.selections.set(active);
            sample.slots.set(9, 45);
            sample.finish(CatalogPanels.draw(sample, "DecorShop#openShop"));
            assertEquals(4, sample.highlights.cardinality());
            assertEquals(36, sample.cells.cardinality());
            assertEquals(9, sample.cells.nextSetBit(0));
        }
    }

    @Test
    void catalogPagesUseDeployedSlotRowsAndAvailableGlyphs() {
        for (String key : CatalogPanels.KEYS) {
            assertEquals(InventoryPage.CATALOG, InventoryPage.lookup(key));
            for (int rows = 1; rows <= 6; rows++) {
                for (int count : new int[] {0, 1, 4, 9, 21, 27, 36, 45, 54}) {
                    Sample c = new Sample(rows);
                    c.slots.set(0, Math.min(c.size, count));
                    assertDoesNotThrow(() -> c.finish(CatalogPanels.draw(c, key)), key);
                }
            }
        }
        for (int n = 0; n <= 36; n++) {
            Sample c = new Sample(6);
            for (int i = 0; i < n; i++) c.slots.set(MenuGrid.fish(i));
            c.slots.set(45, 54);
            CatalogPanels.draw(c, "CollectionMenu#open");
            assertEquals(36, c.cells.get(9, 45).cardinality());
        }
    }

    @Test
    void dayBookMatchesEveryClickableColumn() {
        for (boolean lobby : new boolean[] {true, false}) {
            for (boolean weather : new boolean[] {true, false}) {
                var c =
                        new Sample(5) {
                            @Override
                            String value(int index, String fallback) {
                                return index == 90 && lobby ? "lobby" : fallback;
                            }

                            @Override
                            Material type(int s) {
                                return s == 13 && weather ? Material.FISHING_ROD : Material.PAPER;
                            }

                            @Override
                            void btn(int s, int w, String style, String caption) {
                                assertEquals(52, w);
                                assertEquals(1, s % 3);
                                for (int j = s - 1; j <= s + 1; j++) {
                                    assertTrue(has(j));
                                    assertTrue(Math.abs(x(j) - x(s)) + 8 <= w / 2);
                                }
                                super.btn(s, w, style, caption);
                            }
                        };
                c.slots.set(0);
                c.slots.set(9, lobby ? 27 : 45);
                c.slots.set(39, 42);
                var result = c.finish(CatalogPanels.draw(c, "DayBook#open"));
                var labels = PanelCanvas.plain(result);
                assertTrue(labels.contains(lobby ? "도감 정리" : weather ? "추천 어종" : "오늘의 일감"), labels);
                assertTrue(labels.contains(lobby ? "친구 목록" : "동행 구하기"));
                assertTrue(labels.contains(lobby ? "경매장" : "보스 수첩"));
                assertEquals(!lobby, labels.contains("낚시 대회"));
                assertTrue(labels.contains("전투 보상"));
                assertTrue(c.cells.isEmpty());
                assertEquals(1, c.highlights.cardinality());
                assertTrue(c.highlights.get(22));
            }
        }
    }

    @Test
    void dayBookReservesTheCompassCellOnlyWhenJourneyIsPresent() {
        for (boolean journey : new boolean[] {false, true}) {
            var tiles = new java.util.ArrayList<String>();
            var positions = new java.util.ArrayList<Integer>();
            var c =
                    new Sample(5) {
                        @Override
                        Material type(int s) {
                            return s == 8 && journey ? Material.COMPASS : Material.AIR;
                        }

                        @Override
                        void tile(String style, int x, int y, int w, int h) {
                            if (y == 23) tiles.add(style + "/" + x + "/" + w);
                            super.tile(style, x, y, w, h);
                        }

                        @Override
                        void text(int x, int y, int max, String value, int color) {
                            if (value.equals("살펴보기")) {
                                positions.add(x);
                                assertTrue(x + max / 2 <= (journey ? 150 : 168));
                            }
                            super.text(x, y, max, value, color);
                        }
                    };
            c.slots.set(0);
            c.slots.set(8, journey);
            c.finish(CatalogPanels.draw(c, "DayBook#open"));
            assertEquals(
                    journey
                            ? java.util.List.of("d/8/104", "a/116/34")
                            : java.util.List.of("d/8/160"),
                    tiles);
            assertEquals(java.util.List.of(journey ? 133 : 150), positions);
            assertEquals(journey, c.cells.get(8));
            assertFalse(c.cells.get(0));
        }
    }

    @Test
    void mailTabsAndEmptyStateMatchTheActiveView() {
        for (int view = 0; view < 3; view++) {
            boolean archive = view == 2;
            for (int count : new int[] {0, 1, 7, 27, 28}) {
                var c =
                        new Sample(6) {
                            @Override
                            String value(int index, String fallback) {
                                if (index == 97 && count == 0) return "empty";
                                if (index == 98 && archive) return "archive";
                                return fallback;
                            }

                            @Override
                            void btn(int s, int width, String style, String caption) {
                                if (has(s)) {
                                    assertEquals(52, width);
                                    assertEquals(1, s % 3);
                                }
                                super.btn(s, width, style, caption);
                            }
                        };
                c.slots.set(1);
                c.slots.set(4);
                c.slots.set(7);
                if (count == 0) c.slots.set(22);
                for (int i = 0; i < count; i++) c.slots.set(MenuGrid.slot(i, count, 1, 4, 7));
                c.finish(CatalogPanels.draw(c, view == 0 ? "MailMenu#show" : "LetterMenu#show"));
                assertTrue(c.highlights.get(1 + 3 * view));
                assertEquals(1, c.highlights.cardinality());
                assertEquals(count, c.cells.get(9, 45).cardinality());
            }
        }
    }
}
