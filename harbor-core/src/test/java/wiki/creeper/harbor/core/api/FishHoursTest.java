package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class FishHoursTest {
    @Test
    void schedules() {
        assertEquals("05:00~19:48", FishHours.display(List.of("dawn", "day", "dusk")));
        assertEquals("18:00~07:00", FishHours.display(List.of("night", "dusk", "dawn")));
        assertEquals("05:00~07:00, 18:00~19:48", FishHours.display(List.of("dusk", "dawn")));
        assertEquals("19:48~05:00", FishHours.display(List.of("night")));
        assertEquals("00:00~24:00", FishHours.display(List.of()));
        assertEquals("00:00~24:00", FishHours.display(List.of("day", "dusk", "night", "dawn")));
    }

    @Test
    void sameWorldClockForEveryTick() {
        for (int tick = 0; tick < 24000; tick++) {
            String key =
                    tick >= 23000 || tick < 1000
                            ? "dawn"
                            : tick < 12000 ? "day" : tick < 13800 ? "dusk" : "night";
            assertEquals(key, FishHours.phase(tick));
        }
    }
}
