package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class ForgeSettlementTest {
    private static final Balance DEFAULT = Balance.of(Map.of());

    private static Furnace resume(Furnace f) {
        return Furnace.read(f.snapshot(7, 1), 1);
    }

    @Test
    void tutorialNeverConsumesRealStockAndGrantsOnce() {
        Furnace f = new Furnace();
        f.unlocked = true;
        f.ore = 17;
        f.high = 2;
        f.stones = 13;
        f.gems[4] = 8;
        f.shards = 5;
        f.dust = 3;
        for (int hit = 0; hit < 4; hit++) {
            assertFalse(f.insert());
            assertFalse(f.retrieve());
            assertFalse(f.quench(false, DEFAULT));
            assertEquals(0, f.cost(DEFAULT));
            assertTrue(f.hammer(DEFAULT, 99));
            f = resume(f);
            assertEquals(hit + 1, f.level());
        }
        assertFalse(f.quench(true, DEFAULT));
        assertTrue(f.quench(false, DEFAULT));
        f = resume(f);
        assertFalse(f.quench(false, DEFAULT));
        assertEquals(3, f.gift);
        assertEquals(17, f.ore);
        assertEquals(2, f.high);
        assertEquals(13, f.stones);
        assertEquals(8, f.gems[4]);
        assertEquals(5, f.shards);
        assertEquals(3, f.dust);
        assertEquals(0, f.hits);
        assertEquals(0, f.breaks);
    }

    @Test
    void oneInsertedOreCanOnlyReturnOnceAndBeforeTheFirstStrike() {
        var f = new Furnace();
        f.ore = 2;
        f.lesson = 5;
        assertFalse(f.insert());
        f.unlocked = true;
        assertTrue(f.insert());
        assertFalse(f.insert());
        f = resume(f);
        assertTrue(f.retrieve());
        assertFalse(f.retrieve());
        assertEquals(2, f.ore);
        assertTrue(f.insert());
        assertTrue(f.hammer(DEFAULT, 99));
        f = resume(f);
        assertFalse(f.retrieve());
        assertEquals(1, f.ore);
        assertTrue(f.quench(true, DEFAULT));
        assertFalse(f.quench(true, DEFAULT));
        assertEquals(1, f.gems[1]);
    }

    @Test
    void failureIsFinalAndYieldsOnlyTheAdvertisedShardsAtEveryTier() {
        for (int start = 0; start < Furnace.MAX; start++) {
            var settings =
                    Balance.of(Map.of("forge.chance.s" + start, "0", "forge.fee.s" + start, "123"));
            var f = new Furnace();
            f.lesson = 5;
            f.unlocked = true;
            f.step = start;
            f.ore = 9;
            f.shards = 3;
            f.recycled[8] = 2;
            assertEquals(123, f.cost(settings));
            assertFalse(f.hammer(settings, 0));
            var result = resume(f);
            assertEquals(-1, result.level());
            assertEquals(start + 1, result.lastBreak);
            assertEquals(3 + start + 1, result.shards);
            assertEquals(1, result.hits);
            assertEquals(1, result.breaks);
            assertEquals(9, result.ore);
            assertEquals(2, result.recycled[8]);
            assertEquals(0, result.gems[start + 1]);
            assertFalse(result.quench(false, settings));
            assertFalse(result.retrieve());
            assertThrows(IllegalStateException.class, () -> result.hammer(settings, 0));
            assertEquals(f.snapshot(1, 1), result.snapshot(1, 1));
        }
    }

    @Test
    void everyRefusedUpgradePreservesTheFullPayload() {
        for (int target = 1; target <= 10; target++) {
            var f = new Furnace();
            f.gift = 1;
            f.high = 1;
            f.stones = Furnace.price(DEFAULT, target) - (target == 1 ? 1 : 0);
            f.gems[target] = 1;
            var exact = f.snapshot(1, 1);
            assertFalse(f.enhance(target - 1, target - 1, DEFAULT));
            assertEquals(exact, f.snapshot(1, 1));
            f.stones--;
            refuse(f, target);
            f.stones++;
            if (target == 10) {
                f.high = 0;
                refuse(f, target);
                f.high = 1;
            }
            if (Furnace.requiresGem(target)) {
                f.gems[target] = 0;
                refuse(f, target);
                f.gems[target] = 1;
                f.recycled[target] = 1;
            }
            assertTrue(f.enhance(target - 1, 10, DEFAULT));
            var done = resume(f);
            assertEquals(1, done.gems[target]);
            assertEquals(0, done.recycled[target]);
            assertEquals(target == 10 ? 0 : 1, done.high);
            assertEquals(target == 1 ? 0 : 1, done.gift);
            assertEquals(0, done.stones);
        }
    }

    private static void refuse(Furnace f, int target) {
        var old = f.snapshot(1, 1);
        assertFalse(f.enhance(target - 1, 10, DEFAULT));
        assertEquals(old, f.snapshot(1, 1));
    }

    @Test
    void everySocketPairRoundTripsWithOwnershipAndNoDuplication() {
        for (int first : new int[] {5, 8, 9, 10})
            for (int second : new int[] {5, 8, 9, 10}) {
                if (first == second) continue;
                var f = new Furnace();
                f.gems[first] = 1;
                f.gems[second] = 1;
                f.recycled[second] = 1;
                var before = f.snapshot(1, 1);
                int original = f.exchangeSocket(0, first).orElseThrow();
                assertEquals(first, original);
                var held = f.snapshot(1, 1);
                assertTrue(f.exchangeSocket(original, first).isEmpty());
                assertEquals(held, f.snapshot(1, 1));
                f = resume(f);
                int changed = f.exchangeSocket(original, second).orElseThrow();
                assertEquals(-second, changed);
                assertEquals(1, f.gems[first]);
                assertEquals(1, f.gems[second]);
                assertEquals(0, f.recycled[second]);
                f = resume(f);
                assertEquals(0, f.exchangeSocket(changed, 0).orElseThrow());
                assertTrue(f.exchangeSocket(0, 0).isEmpty());
                assertEquals(before, f.snapshot(1, 1));
            }
    }

    @Test
    void invalidAndUnavailableSocketsAreSideEffectFree() {
        var f = new Furnace();
        f.gems[5] = 1;
        for (int n : new int[] {1, 4, 7, 11, 15, 16, 100, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            var saved = f.snapshot(1, 1);
            assertTrue(f.exchangeSocket(n, 5).isEmpty());
            assertTrue(f.exchangeSocket(-n, 5).isEmpty());
            assertTrue(f.exchangeSocket(5, n).isEmpty());
            assertTrue(f.exchangeSocket(-5, 10).isEmpty());
            assertEquals(saved, f.snapshot(1, 1));
        }
        f.recycled[10] = Integer.MAX_VALUE;
        var saved = f.snapshot(1, 1);
        assertTrue(f.exchangeSocket(-10, 5).isEmpty());
        assertEquals(saved, f.snapshot(1, 1));
    }
}
