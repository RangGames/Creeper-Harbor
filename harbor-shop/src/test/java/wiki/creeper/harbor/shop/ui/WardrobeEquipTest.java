package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class WardrobeEquipTest {
    @Test
    void onlyTheFirstOutfitHandsControlBackToReo() {
        var flags = new HashSet<String>();
        assertFalse(ShopMenus.awaitingOutfit(flags::contains));
        flags.add("tutorial/reo_started");
        assertFalse(ShopMenus.awaitingOutfit(flags::contains));
        flags.add("tutorial/reo_met");
        assertTrue(ShopMenus.awaitingOutfit(flags::contains));
        for (var stage : List.of("equipped", "dressed", "supplied")) {
            flags.add("tutorial/reo_" + stage);
            assertFalse(ShopMenus.awaitingOutfit(flags::contains));
            flags.remove("tutorial/reo_" + stage);
        }
    }
}
