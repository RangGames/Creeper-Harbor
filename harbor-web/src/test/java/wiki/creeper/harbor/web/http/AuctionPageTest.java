package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.economy.api.AuctionListingInfo;
import wiki.creeper.harbor.economy.api.AuctionPage;
import wiki.creeper.harbor.economy.api.AuctionTrades;

class AuctionPageTest {
    @Test
    void publicTradesContainOnlyPriceQuantityAndTime() {
        var result =
                ModuleRoutes.auctionTrades(
                        new AuctionTrades(
                                        "harbor:item/bait/test",
                                        Instant.EPOCH,
                                        7,
                                        true,
                                        List.of(new AuctionTrades.Sale(Instant.EPOCH, 3, 1000)),
                                        List.of(
                                                new AuctionTrades.Bucket(
                                                        0, 1, 3, 1000, 33333, 33333)))
                                .withLore(List.of("품질 ★3", "크기 32.4cm")));
        assertEquals(List.of("품질 ★3", "크기 32.4cm"), result.get("lore"));
        assertEquals(
                Set.of("item_id", "days", "as_of", "comparable", "lore", "items", "series"),
                result.keySet());
        assertEquals(
                List.of(Map.of("sold_at", Instant.EPOCH.toString(), "amount", 3, "price", 1000L)),
                result.get("items"));
    }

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
        assertFalse(page.containsKey("featured"));
        var first =
                ModuleRoutes.auctionPage(
                        new AuctionPage(
                                listings,
                                OptionalLong.of(1),
                                List.of(
                                        new AuctionPage.Featured(listings.getFirst(), 2),
                                        new AuctionPage.Featured(plain, 1)),
                                300));
        assertEquals(page.get("items"), first.get("items"));
        assertEquals(page.get("next"), first.get("next"));
        assertEquals("1970-01-01T00:05:00Z", first.get("featured_refresh_at"));
        var featured = (List<?>) first.get("featured");
        assertEquals("premium_plus", ((Map<?, ?>) featured.getFirst()).get("featured_tier"));
        assertEquals(skins.getFirst(), ((Map<?, ?>) featured.getFirst()).get("icon_key"));
        assertEquals("premium", ((Map<?, ?>) featured.getLast()).get("featured_tier"));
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
