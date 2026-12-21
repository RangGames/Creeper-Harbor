package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class FurnaceTest {
    private static final Balance B = Balance.of(Map.of());

    @Test
    void ratesAndReload() {
        Furnace f = new Furnace();
        for (var source : Furnace.Source.values()) {
            for (int r = 0; r < 10000; r++) f.roll(B, source, r);
        }
        assertArrayEquals(new int[] {40, 80, 180}, f.drops);
        assertEquals(300, f.ore);
        var settings = Balance.of(Map.of("forge.drop.hunt", "0.25"));
        assertTrue(f.roll(settings, Furnace.Source.HUNT, 24));
        assertFalse(f.roll(settings, Furnace.Source.HUNT, 25));
        assertArrayEquals(new int[] {10000, 10002, 10000}, f.attempts);
    }

    @Test
    void tutorialAndSeason() {
        Furnace f = new Furnace();
        f.roll(B, Furnace.Source.GATHER, 0);
        for (int i = 0; i < 4; i++) {
            assertEquals(0, f.cost(B));
            assertTrue(f.hammer(B, 99));
            f = Furnace.read(f.snapshot(i, 1), 1);
        }
        assertTrue(f.quench(false, B));
        assertFalse(f.quench(false, B));
        assertEquals(0, f.found);
        assertTrue(f.improve(1, B));
        assertFalse(f.improve(1, B));
        assertTrue(f.insert());
        assertFalse(f.insert());
        for (int i = 0; i < 15; i++) assertTrue(f.hammer(B, 0));
        assertTrue(f.quench(true, B));
        assertEquals(1, f.gems[15]);
        f.style = 1;
        f.effects = 2;
        f.recycled[8] = 1;
        var saved = f.snapshot(99, 1);
        assertEquals(saved, Furnace.read(saved, 1).snapshot(99, 1));
        var reset = Furnace.read(saved, 2);
        assertEquals(0, reset.gems[15]);
        assertEquals(0, reset.recycled[8]);
        assertEquals(65535, reset.found);
        assertEquals(1, reset.style);
        assertFalse(reset.practice());
    }

    @Test
    void riskAndRewards() {
        Furnace f = new Furnace();
        f.lesson = 5;
        f.unlocked = true;
        f.step = 8;
        assertEquals(350, f.cost(B));
        assertFalse(f.hammer(B, 60));
        assertEquals(9, f.shards);
        assertEquals(-1, f.step);
        f.step = 8;
        assertTrue(f.hammer(B, 59));
        assertTrue(f.quench(false, B));
        assertEquals(60, f.stones);
        f.step = 10;
        assertTrue(f.quench(false, B));
        assertEquals(180, f.stones);
        assertEquals(1, f.high);
        f.step = 15;
        assertTrue(f.quench(false, B));
        assertEquals(32, f.essence);
        assertEquals(251, f.high);
    }

    @Test
    void costsAndBreakthrough() {
        Furnace f = new Furnace();
        f.stones = 648;
        f.high = 1;
        for (int i = 1; i <= 10; i++) {
            if (Furnace.requiresGem(i)) {
                int before = f.stones;
                assertFalse(f.improve(i, B));
                assertEquals(before, f.stones);
                f.recycled[i] = 1;
            }
            assertTrue(f.improve(i, B));
            assertEquals(0, f.recycled[i]);
        }
        assertEquals(0, f.stones);
        assertEquals(0, f.high);
        assertFalse(f.improve(11, B));
    }

    @Test
    void rodCapAndCumulativeStats() {
        assertEquals(3, Furnace.cap(Map.of()));
        for (int cap : new int[] {3, 5, 8, 9, 10})
            assertEquals(cap, Furnace.cap(Map.of("forge_cap", (double) cap)));
        assertEquals(10, Furnace.cap(Map.of("forge_cap", 99.0)));
        Map<String, Double> stats = new java.util.HashMap<>();
        ForgeRod.stats(10, stats, B);
        assertEquals(.10, stats.get("cast_distance"), 1e-6);
        assertEquals(-.05, stats.get("bite_wait"), 1e-6);
        assertEquals(1.0, stats.get("line_strength"), 1e-6);
        assertEquals(.02, ForgeRod.seaBonus(-10, "ash_trench", B), 1e-6);
        assertEquals(0.0, ForgeRod.seaBonus(10, "swamp", B), 1e-6);
    }

    @Test
    void displayedCostMatchesConsumptionAtEveryTier() {
        for (int tier = 1; tier <= 10; tier++) {
            Furnace f = new Furnace();
            f.gift = 2;
            var cost = f.costFor(tier, B);
            assertEquals(tier == 1 ? 2 : 0, cost.practice());
            assertEquals(Furnace.price(B, tier) - cost.practice(), cost.normal());
            assertEquals(tier == 10 ? 1 : 0, cost.upper());
            assertEquals(tier == 5 || tier == 8 || tier == 10 ? tier : 0, cost.gemLevel());
            f.stones = cost.normal() - 1;
            f.high = cost.upper();
            f.recycled[tier] = 1;
            assertFalse(cost.available(f));
            assertFalse(f.improve(tier, B));
            assertEquals(1, f.recycled[tier]);
            f.stones++;
            assertTrue(cost.available(f));
            assertTrue(f.improve(tier, B));
            assertEquals(0, f.stones);
            assertEquals(0, f.high);
            assertEquals(2 - cost.practice(), f.gift);
            assertEquals(cost.gemLevel() == 0 ? 1 : 0, f.recycled[tier]);
        }
    }

    @Test
    void secondUpgradeUsesTheConfiguredStoneCostWithoutPracticeCredit() {
        Furnace f = new Furnace();
        f.gift = 3;
        assertEquals(5, f.costFor(2, B).normal());
        f.crush(5, B);
        assertTrue(f.costFor(2, B).available(f));
        var settings = Balance.of(Map.of("forge.price.s2", "7"));
        assertEquals(7, f.costFor(2, settings).normal());
        assertFalse(f.improve(2, settings));
        assertTrue(f.improve(2, B));
        assertEquals(3, f.gift);
    }
}
