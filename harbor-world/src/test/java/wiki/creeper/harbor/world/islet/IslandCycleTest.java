package wiki.creeper.harbor.world.islet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.world.api.IsletTheme;

class IslandCycleTest {
    @Test
    void offshoreSlotCoversAllThreeRegionsAndKeepsAshWeights() {
        var regions = new HashMap<Integer, Integer>();
        var themes = new HashMap<IsletTheme, Integer>();
        for (int cycle = 0; cycle < 90; cycle++) {
            int area = Archipelago.deepArea(cycle);
            regions.merge(area, 1, Integer::sum);
            if (area == 4) themes.merge(Archipelago.ashTheme(cycle), 1, Integer::sum);
        }
        assertEquals(30, regions.get(2));
        assertEquals(30, regions.get(3));
        assertEquals(30, regions.get(4));
        assertEquals(20, themes.get(IsletTheme.VOLCANO));
        assertEquals(10, themes.get(IsletTheme.RUINS));
    }
}
