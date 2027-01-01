package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class AuctionIconTest {
    @Test
    void variantsUseTheStoredModelRatherThanTheItemName() {
        String rod = "harbor:item/rod/harbor_standard";
        for (String skin : List.of("harbor:cosmetic/rod/coral", "harbor:cosmetic/rod/creeper"))
            assertEquals(skin, AuctionHouse.variantKey(rod, skin));
        String fish = "harbor:fish/yoonseul/calm_bay_shad";
        assertEquals(fish, AuctionHouse.variantKey("harbor:fish/calm_bay_gizzard_shad", fish));
        assertNull(AuctionHouse.variantKey(rod, "harbor:rod/harbor_standard"));
        assertNull(AuctionHouse.variantKey(rod, fish));
        assertNull(
                AuctionHouse.variantKey("harbor:item/boat/repair_kit", "harbor:boat/repair_kit"));
    }

    @Test
    void malformedModelKeysDoNotLeaveTheServer() {
        String base = "harbor:cosmetic/rod/";
        for (String suffix :
                List.of(
                        "",
                        "/a",
                        "a//b",
                        "../x",
                        ".a",
                        "a.",
                        "x/./y",
                        "A",
                        "a.png",
                        "a.webp",
                        "a.json",
                        "a:b",
                        "a?b",
                        "a".repeat(161)))
            assertNull(AuctionHouse.variantKey("harbor:item/rod/a", base + suffix), suffix);
    }
}
