package wiki.creeper.harbor.fishing.session;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class LurePortionTest {
    @Test
    void legacyBundleKeepsAllSparesAndOnePartialLure() {
        var old = LurePortion.of(13, 18, 100);
        assertTrue(old.needsSplit());
        assertEquals(12, old.spares());
        assertEquals(18, old.left());
        assertEquals(17, old.spend().left());
        assertEquals(12, old.spend().spares());
    }

    @Test
    void firstChargeOnlySplitsWhenThereAreSpares() {
        var fresh = LurePortion.of(7, 100, 100);
        assertFalse(fresh.needsSplit());
        assertTrue(fresh.needsSpace());
        assertEquals(new LurePortion(6, 99, 100), fresh.spend());
        assertTrue(fresh.spend().needsSplit());
        assertFalse(LurePortion.of(1, 100, 100).needsSpace());
        assertFalse(LurePortion.of(1, 18, 100).needsSpace());
    }

    @Test
    void lastChargeNeverConsumesTheSpares() {
        var last = LurePortion.of(13, 1, 100);
        assertFalse(last.needsSpace());
        assertFalse(last.spend().needsSplit());
        assertEquals(new LurePortion(12, 0, 100), last.spend());
        assertEquals(new LurePortion(0, 0, 100), LurePortion.of(1, 1, 100).spend());
    }

    @Test
    void oneChargeIsConservedAcrossAllStackSizesAndCounters() {
        for (int n = 1; n <= 64; n++) {
            for (int left = 1; left <= 100; left++) {
                var state = LurePortion.of(n, left, 100);
                var next = state.spend();
                assertEquals((n - 1) * 100 + left - 1, next.spares() * 100 + next.left());
                assertEquals(n > 1 && left > 1, state.needsSpace());
            }
        }
    }

    @Test
    void prefersLowestRemainingCountAndKeepsOffhandOnTies() {
        assertTrue(LurePortion.prefer(18, 100));
        assertTrue(LurePortion.prefer(1, 18));
        assertFalse(LurePortion.prefer(100, 18));
        assertFalse(LurePortion.prefer(18, 18));
        assertFalse(LurePortion.prefer(0, 0));
    }

    @Test
    void replacesOnlyTheUsageLineWithoutDuplicatingIt() {
        var effect = Component.text("입질 대기 −15%");
        var usage = Component.text("사용 ").append(Component.text("100회"));
        var hint = Component.text("미끼");
        var left = Component.text("남은 사용 횟수 18/100회");
        assertEquals(
                List.of(effect, left, hint),
                LureStacks.withRemaining(List.of(effect, usage, hint), "사용 100회", left));
        assertEquals(
                List.of(effect, left), LureStacks.withRemaining(List.of(effect), "사용 100회", left));
    }
}
