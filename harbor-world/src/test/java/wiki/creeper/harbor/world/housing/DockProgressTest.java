package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DockProgressTest {
    @Test
    void emptyPlotStartsAtOne() {
        var dock = DockProgress.of("", " ", 0, 24, 0, 0, 32, 10, 5);
        assertEquals(1, dock.level());
        assertEquals("◇◇◇◇◇◇", dock.bar());
    }

    @Test
    void eachGoalCountsOnlyOnceAndRespectsSettings() {
        var dock = DockProgress.of("A", "B", 12, 28, 10, 5, 32, 11, 6);
        assertEquals(4, dock.level());
        assertEquals("◆◆◆◇◇◇", dock.bar());
        var complete = DockProgress.of("A", "B", 12, 32, 10, 5, 32, 10, 5);
        assertEquals(7, complete.level());
        assertEquals("◆◆◆◆◆◆", complete.bar());
    }

    @Test
    void removingCurrentTankDoesNotLeaveAnEarnedPoint() {
        assertEquals(6, DockProgress.of("A", "B", 0, 32, 100, 50, 32, 10, 5).level());
    }
}
