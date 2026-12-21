package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BakeryGameTest {
    private static BakeryGame room(int size) {
        BakeryGame g = new BakeryGame(new Random(42));
        for (int i = 0; i < size; i++) assertTrue(g.add(new UUID(0, i), "shop" + i));
        return g;
    }

    private static void advance(BakeryGame g, int steps) {
        for (int i = 0; i < steps; i++) g.step();
    }

    @Test
    void siteAndTimeout() {
        BakeryGame g = room(12);
        assertFalse(g.add(new UUID(0, 12), "extra"));
        g.start();
        Shop first = g.shops.get(new UUID(0, 0));
        assertTrue(g.choose(first, 0));
        assertFalse(g.choose(g.shops.get(new UUID(0, 1)), 0));
        advance(g, 899);
        assertEquals(Phase.SITE, g.phase);
        g.step();
        assertEquals(Phase.FIT, g.phase);
        assertEquals(
                12,
                g.shops.values().stream()
                        .filter(s -> !s.out && s.site >= 0)
                        .map(s -> s.site)
                        .distinct()
                        .count());
        assertEquals(0, first.site);
        g.shops.values().removeIf(o -> o != first);
        first.build(4, Build.SHELF);
        assertTrue(first.register(4, 0, 0));
        g.step();
        assertEquals(Phase.PREP, g.phase);
        first.oven = 0;
        advance(g, 45);
        assertEquals(100, first.racks.get(4).trays.get(0).stock);
        assertEquals(Phase.COUNT, g.phase);
        advance(g, 100);
        assertEquals(Phase.OPEN, g.phase);
        assertEquals(1, g.day);
        assertEquals(900, g.remaining);
        assertEquals(74500 - 34 * 375, first.money);
        advance(g, 1080);
        assertEquals(Phase.REST, g.phase);
        assertTrue(first.reports.getFirst().sales() > 0);
        assertEquals(0, first.reports.getFirst().waste());
    }

    @Test
    void wallsCannotSealOffStock() {
        Shop s = new Shop("store");
        s.build(0, Build.SHELF);
        s.build(1, Build.WALL);
        s.build(9, Build.WALL);
        assertFalse(s.floor.containsKey(9));
        assertEquals(19, s.freeWalls);
        assertTrue(s.next(DOOR, 0) >= 0);
        s.build(DOOR, Build.WALL);
        assertFalse(s.floor.containsKey(DOOR));
        s.remove(1);
        assertEquals(20, s.freeWalls);
        s.build(1, Build.SHELF);
        s.build(2, Build.SHELF);
        assertEquals(2, s.racks.size());
        assertEquals(74500, s.money);
        s.register(0, 0, 2);
        assertTrue(s.bake(2));
        s.remove(0);
        assertTrue(s.racks.containsKey(0));
        assertFalse(s.register(0, 0, 3));
    }

    @Test
    void researchAndCaps() {
        Shop s = new Shop("store");
        assertFalse(s.study(6));
        s.money = 20000000;
        assertTrue(s.study(6));
        assertFalse(s.study(7));
        assertTrue(s.study(10));
        assertFalse(s.study(9));
        assertEquals(18800000, s.money);
        for (int i = 0; i < 6; i++) {
            s.upgrade(0);
            s.upgrade(1);
        }
        assertEquals(4, s.slots);
        assertEquals(500, s.capacity);
        assertEquals(13800000, s.money);
        s.xp[0] = 99;
        assertEquals(1500, s.price(0));
        s.xp[0]++;
        assertEquals(1950, s.price(0));
        s.xp[0] = 250;
        assertEquals(2530, s.price(0));
        s.upgrade(2);
        s.upgrade(2);
        s.upgrade(3);
        assertEquals(12400000, s.money);
        assertTrue(s.chef && s.tout);
        s.upgrade(4);
        s.upgrade(5);
        assertFalse(s.chef || s.tout);
    }

    @Test
    void loansAndBankruptcy() {
        BakeryGame g = room(1);
        Shop s = g.shops.values().iterator().next();
        s.loan(300000);
        s.loan(10000);
        assertEquals(300000, s.debt);
        g.open();
        assertEquals(383700, s.debt);
        s.loan(-100000);
        assertEquals(283700, s.debt);
        s.debt = 990000;
        s.loan(100000);
        assertEquals(990000, s.debt);
        g.open();
        assertFalse(s.out);
        g.open();
        assertTrue(s.out);
        g.step();
        assertEquals(Phase.END, g.phase);
    }

    @Test
    void discardWagesAndReports() {
        BakeryGame g = room(1);
        Shop s = g.shops.values().iterator().next();
        s.build(12, Build.SHELF);
        s.register(12, 0, 0);
        s.bake(0);
        s.sales = 10000;
        s.chef = true;
        s.tout = true;
        g.day = 2;
        g.event = 2;
        g.closeDay();
        Report report = s.reports.getFirst();
        assertEquals(12, report.waste());
        assertEquals(21000, report.fees());
        assertEquals(0, s.racks.get(12).trays.get(0).stock);
        assertEquals(0, s.sales);
        for (int i = 0; i < 5; i++) {
            s.money += 40000;
            s.build(i, Build.TREE);
        }
        g.day = 3;
        g.closeDay();
        assertEquals(2, s.inspection);
    }

    @Test
    void twelvePlayerFullRun() {
        for (int length : new int[] {12, 18, 24, 30, 36}) {
            BakeryGame g = room(12);
            g.last = length;
            g.start();
            int n = 0;
            for (Shop s : g.shops.values()) assertTrue(g.choose(s, n++));
            g.step();
            for (Shop s : g.shops.values()) {
                s.build(12, Build.SHELF);
                s.build(14, Build.SHELF);
                s.register(12, 0, 0);
                s.register(14, 0, 0);
            }
            g.step();
            for (Shop s : g.shops.values()) s.oven = 0;
            for (int i = 0; i < length * 2100 && g.phase != Phase.END; i++) {
                if (g.phase == Phase.REST && g.remaining == 900)
                    for (Shop s : g.shops.values()) s.oven = 0;
                g.step();
            }
            assertEquals(Phase.END, g.phase);
            assertEquals(length, g.day);
            long previous = Long.MAX_VALUE;
            for (Shop s : g.ranking()) {
                assertEquals(length, s.reports.size());
                assertTrue(s.visitors.isEmpty());
                assertTrue(s.money <= previous);
                previous = s.money;
                assertTrue(s.reports.getFirst().buyers() > 0);
                assertTrue(s.money >= 0);
            }
        }
    }
}
