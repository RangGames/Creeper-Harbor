package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.ItemId;

class StarterToolsTest {
    @Test
    void wearStopsAtOneEvenForLargeHits() {
        assertEquals(1, StarterTools.allowedDamage(64, 0, 1));
        assertEquals(1, StarterTools.allowedDamage(64, 62, 10));
        assertEquals(0, StarterTools.allowedDamage(64, 63, 1));
        assertEquals(0, StarterTools.allowedDamage(64, 64, 1));
    }

    @Test
    void everySubsetReceivesOnlyMissingToolsEvenAfterAnInterruptedClaim() {
        var kit =
                List.of(
                        ItemId.parse("item/rod/apprentice_bamboo"),
                        ItemId.parse("item/tool/rake"),
                        ItemId.parse("item/tool/bugnet"));
        for (int mask = 0; mask < 8; mask++) {
            var owned = new HashSet<ItemId>();
            for (int i = 0; i < kit.size(); i++) if ((mask & (1 << i)) != 0) owned.add(kit.get(i));
            var expected = kit.stream().filter(id -> !owned.contains(id)).toList();
            owned.add(ItemId.parse("item/bait/worm"));
            assertEquals(expected, StarterTools.missing(owned));
            for (int i = 0; i < expected.size(); i++) {
                owned.add(expected.get(i));
                assertEquals(expected.subList(i + 1, expected.size()), StarterTools.missing(owned));
            }
            assertTrue(StarterTools.missing(owned).isEmpty());
        }
    }
}
