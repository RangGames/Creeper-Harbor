package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorldStatusTest {
    @Test
    void fishingPhaseBoundariesAndMidnight() {
        check(22999, "04:59", "night");
        check(23000, "05:00", "dawn");
        check(0, "06:00", "dawn");
        check(999, "06:59", "dawn");
        check(1000, "07:00", "day");
        check(11999, "17:59", "day");
        check(12000, "18:00", "dusk");
        check(13799, "19:47", "dusk");
        check(13800, "19:48", "night");
        check(17999, "23:59", "night");
        check(18000, "00:00", "night");
    }

    private static void check(long ticks, String clock, String phase) {
        assertEquals(clock, WorldStatus.clock(ticks));
        assertEquals(phase, WorldStatus.phase(ticks));
    }
}
