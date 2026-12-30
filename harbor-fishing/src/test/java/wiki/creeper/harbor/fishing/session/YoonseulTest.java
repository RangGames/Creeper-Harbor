package wiki.creeper.harbor.fishing.session;

import static org.junit.jupiter.api.Assertions.*;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

final class YoonseulTest {
    @Test
    void independentRoll() {
        var a = new SplittableRandom(145);
        var b = new SplittableRandom(145);
        int found = 0;
        for (int i = 0; i < 100000; i++) {
            boolean hit = CatchRewards.rolls(.001, a);
            assertEquals(b.nextDouble() < .001, hit);
            if (hit) found++;
        }
        assertTrue(found > 60 && found < 140);
        assertFalse(CatchRewards.rolls(0, a));
        assertFalse(CatchRewards.rolls(1.1, a));
        assertTrue(CatchRewards.rolls(1, a));
    }
}
