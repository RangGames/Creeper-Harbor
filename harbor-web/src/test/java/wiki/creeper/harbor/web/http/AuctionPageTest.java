package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.economy.api.AuctionListingInfo;
import wiki.creeper.harbor.economy.api.AuctionPage;

class AuctionPageTest {
    @Test
    void optionalAppearanceIsPerListing() {
        var seller = new UUID(0, 1);
        var time = Instant.EPOCH;
        String rod = "harbor:item/rod/harbor_standard";
        var plain =
                new AuctionListingInfo(
                        1, seller, "seller", rod, "rod", "gear", 1, 1000, time, time);
        var skins = List.of("harbor:cosmetic/rod/creeper", "harbor:cosmetic/rod/coral");
        var listings = new ArrayList<AuctionListingInfo>();
        for (String key : skins)
            listings.add(
                    new AuctionListingInfo(
                            3 - listings.size(),
                            seller,
                            "seller",
                            rod,
                            "rod",
                            "gear",
                            1,
                            1000,
                            time,
                            time,
                            key));
        listings.add(plain);
        var page = ModuleRoutes.auctionPage(new AuctionPage(listings, OptionalLong.of(1)));
        assertEquals("1", page.get("next"));
        var rows = (List<?>) page.get("items");
        assertEquals(3, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            var row = (Map<?, ?>) rows.get(i);
            assertEquals(rod, row.get("item_id"));
            assertEquals(1000L, row.get("price"));
            if (i < 2) assertEquals(skins.get(i), row.get("icon_key"));
            else assertFalse(row.containsKey("icon_key"));
            assertEquals(i < 2 ? 11 : 10, row.size());
        }
    }
}
