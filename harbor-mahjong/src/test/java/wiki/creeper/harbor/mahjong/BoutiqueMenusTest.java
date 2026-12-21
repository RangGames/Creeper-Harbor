package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;
import static wiki.creeper.harbor.mahjong.BoutiqueControls.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class BoutiqueMenusTest {
    private final View v = new View(new UUID(0, 1));
    private final BakeryGame g = new BakeryGame(new Random(13));
    private final Map<Integer, BakeryGame> games = new LinkedHashMap<>();

    private BoutiquePanel page(Tab tab) {
        v.tab = tab;
        BoutiquePanel p = BoutiqueMenus.build(v, games);
        assertTrue(p.cells.size() <= 52);
        boolean[][] used = new boolean[p.lines][p.width];
        for (var c : p.cells) {
            for (int y = c.row(); y < c.row() + c.rows(); y++)
                for (int x = c.x(); x < c.x() + c.width(); x++) {
                    assertFalse(used[y][x]);
                    used[y][x] = true;
                }
            if (!c.label().startsWith("@"))
                for (String line : c.label().split("\\n", -1)) {
                    assertEquals(line, BoutiquePanel.fit(line, c.width()), tab + " " + c);
                }
        }
        var frame = new BoutiqueFrame();
        frame.panel = p;
        byte[] bytes = frame.encode(games.get(v.room), v.owner, v.wide ? 16 : 0, true);
        assertEquals(p.home ? 0 : p.cells.size(), bytes[19]);
        return p;
    }

    @Test
    void tutorialIsPersonalAndKeepsFeedback() {
        start();
        var on =
                page(Tab.SETTINGS).cells.stream()
                        .filter(c -> c.action() == 96)
                        .findFirst()
                        .orElseThrow();
        assertEquals("튜토리얼   ON", on.label());
        assertEquals(BoutiquePanel.ACCENT, on.style());
        v.tutorial = false;
        var off =
                page(Tab.SETTINGS).cells.stream()
                        .filter(c -> c.action() == 96)
                        .findFirst()
                        .orElseThrow();
        assertEquals("튜토리얼   OFF", off.label());
        assertEquals(BoutiquePanel.BUTTON, off.style());
        assertTrue(new View(new UUID(0, 2)).tutorial);
        assertTrue(page(Tab.SHOP).cells.stream().anyMatch(c -> c.action() == 58));
        g.phase = Phase.SITE;
        assertTrue(page(Tab.SHOP).cells.stream().noneMatch(c -> c.label().contains("1단계")));
        var f = new BoutiqueFrame();
        f.tutorial = false;
        for (Phase phase : List.of(Phase.FIT, Phase.PREP, Phase.COUNT, Phase.OPEN, Phase.REST)) {
            g.phase = phase;
            assertEquals(0, f.encode(g, v.owner, 0, false)[22]);
        }
        f.tool = 2;
        assertEquals(13, f.encode(g, v.owner, 0, false)[22]);
        f.tool = 1;
        shop(g, v).news = "자금이 부족합니다";
        assertEquals(9, f.encode(g, v.owner, 0, false)[22]);
        shop(g, v).news = "";
        f.tutorial = true;
        assertEquals(1, f.encode(g, v.owner, 0, false)[22]);
    }

    @Test
    void rankingKeepsAllTwelveNamesCentered() {
        start();
        for (int i = 2; i <= 12; i++) g.add(new UUID(0, i), "매장" + i);
        g.phase = Phase.END;
        Set<String> labels = new HashSet<>();
        for (v.page = 0; v.page < 3; v.page++) {
            for (var c : page(Tab.RANK).cells)
                if (c.label().startsWith("@")) {
                    assertEquals(3, c.rows());
                    labels.add(c.label());
                }
        }
        assertEquals(12, labels.size());
    }

    private void start() {
        games.put(1, g);
        v.room = 1;
        g.add(v.owner, "테스트");
    }

    @Test
    void firstDayUsingTheVisibleActions() {
        assertTrue(page(Tab.SHOP).home);
        assertTrue(page(Tab.ROOMS).cells.stream().anyMatch(c -> c.action() == 22));
        start();
        Shop s = shop(g, v);
        page(Tab.SHOP);
        act(v, g, 22, false);
        assertEquals(Phase.SITE, g.phase);
        page(Tab.SHOP);
        act(v, g, 18, false);
        assertEquals(-1, s.site);
        act(v, g, 31, false);
        g.step();
        assertEquals(1, BoutiqueFrame.guide(g, s, 1));
        act(v, g, 46, false);
        assertEquals(Tab.BUILD, v.tab);
        page(v.tab);
        act(v, g, 9, false);
        act(v, g, 19, false);
        assertEquals(2, BoutiqueFrame.guide(g, s, 1));
        assertEquals(Tab.RACK, v.tab);
        page(v.tab);
        act(v, g, 10, false);
        g.step();
        assertEquals(Phase.PREP, g.phase);
        assertEquals(3, BoutiqueFrame.guide(g, s, 1));
        act(v, g, 47, false);
        assertEquals(Tab.OVEN, v.tab);
        assertEquals(
                10,
                page(v.tab).cells.stream()
                        .filter(c -> c.icon() >= 0)
                        .findFirst()
                        .orElseThrow()
                        .action());
        act(v, g, 10, false);
        assertEquals(Tab.SHOP, v.tab);
        assertEquals(4, BoutiqueFrame.guide(g, s, 1));
        for (int i = 0; i < 60 && g.phase == Phase.PREP; i++) g.step();
        assertEquals(Phase.COUNT, g.phase);
        assertTrue(s.stocked(true));
        assertEquals(6, BoutiqueFrame.guide(g, s, 1));
        for (int i = 0; i < 100; i++) g.step();
        assertEquals(Phase.OPEN, g.phase);
        assertEquals(0, BoutiqueFrame.guide(g, s, 1));
    }

    @Test
    void pagesAndExpandedShop() {
        for (int i = 1; i <= 9; i++) {
            BakeryGame room = new BakeryGame(new Random(i));
            room.add(new UUID(1, i), "방장");
            games.put(i, room);
        }
        v.page = 2;
        page(Tab.ROOMS);
        assertEquals(Map.of(27, 9), v.invites);
        v.page = 0;
        start();
        Shop s = shop(g, v);
        g.phase = Phase.REST;
        s.build(0, Build.SHELF);
        Arrays.fill(s.known, true);
        s.slots = 4;
        s.capacity = 500;
        s.register(0, 0, 6);
        s.racks.get(0).trays.get(0).stock = 500;
        s.reports.add(new Report(1, 12, 8, 6, 2, 12000, 5000, 500, 6500, "좋음"));
        for (boolean wide : new boolean[] {false, true}) {
            v.wide = wide;
            for (Tab tab : Tab.values()) if (tab != Tab.ROOMS) page(tab);
            for (int i = 0; i < 3; i++) {
                v.office = i;
                page(Tab.OFFICE);
            }
            g.phase = Phase.END;
            page(Tab.RANK);
            page(Tab.REPORT);
            g.phase = Phase.REST;
        }
    }

    @Test
    void competingPlotsAndQuickOpening() {
        start();
        UUID rival = new UUID(0, 2);
        g.add(rival, "abcdefghijklmnop");
        g.start();
        var s = shop(g, v);
        for (boolean wide : new boolean[] {false, true}) {
            v.wide = wide;
            assertEquals(12, page(Tab.SHOP).cells.stream().filter(c -> c.icon() == -2).count());
        }
        act(v, g, 23, false);
        assertTrue(g.choose(g.shops.get(rival), 5));
        act(v, g, 31, false);
        assertEquals(-1, s.site);
        assertTrue(page(Tab.SHOP).cells.stream().noneMatch(c -> c.action() == 31));
        act(v, g, 30, false);
        assertNotEquals(5, v.plot);
        act(v, g, 31, false);
        g.step();
        draw(v, games);
        assertEquals(Phase.FIT, g.phase);
        act(v, g, 63, false);
        page(Tab.PLOTS);
        if (s.site != 8) act(v, g, 26, false);
        act(v, g, 31, false);
        assertEquals(8, s.site);
        assertTrue(s.recommends(3));
        assertFalse(s.recommends(2));
        act(v, g, 19, false);
        assertEquals(Tab.RACK, v.tab);
        assertTrue(
                page(v.tab).cells.stream()
                        .anyMatch(c -> c.action() == 12 && c.style() == BoutiquePanel.ACCENT));
        act(v, g, 12, false);
        g.shops.remove(rival);
        g.step();
        draw(v, games);
        assertEquals(Tab.FIRST, v.tab);
        assertTrue(page(v.tab).cells.stream().anyMatch(c -> c.action() == 32));
        act(v, g, 32, false);
        assertTrue(s.ready);
        assertEquals(12, s.racks.get(10).trays.getFirst().stock);
        assertEquals(72300, s.money);
        g.step();
        assertEquals(Phase.COUNT, g.phase);
        for (int i = 0; i < 100; i++) g.step();
        assertEquals(Phase.OPEN, g.phase);
        var frame = new BoutiqueFrame();
        s.saleTicks = 14;
        s.saleCell = 10;
        s.saleValue = 132000;
        byte[] data = frame.encode(g, v.owner, 0, false);
        assertEquals(11, data[19]);
        assertEquals(132000, (data[20] & 255) + 256 * (data[21] & 255) + 65536 * (data[336] & 255));
        s.racks.clear();
        for (int i = 0; i < 14; i++) g.step();
        assertEquals(0, frame.encode(g, v.owner, 0, false)[19]);
    }
}
