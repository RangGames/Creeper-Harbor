package wiki.creeper.harbor.shop.command;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings.NameChange;
import wiki.creeper.harbor.shop.util.UuidV7;

class ShopDialogTest {
    private static CosmeticDef product(String id, String name, int price, boolean giftable) {
        return new CosmeticDef(
                HarborId.parse("cosmetic/" + id),
                name,
                List.of(),
                CosmeticDef.Category.ROD_SKIN,
                Grade.RARE,
                price,
                CosmeticDef.Availability.PERMANENT,
                0,
                null,
                "harbor:cosmetic/rod/coral",
                null,
                null,
                null,
                null,
                null,
                null,
                giftable,
                -1,
                null,
                null,
                null,
                false);
    }

    private final CosmeticDef coral = product("rod_coral", "산호 낚싯대", 600, true);
    private final PlayerRef sailor = new PlayerRef(UUID.randomUUID(), "SeaWind");

    @Test
    void catalogSearchUsesProductNamesAndLegacyIdsAndFiltersBeforePaging() {
        var pearl = product("rod_pearl", "진주 낚싯대", 400, true);
        var excluded = product("rod_test", "산호 낚싯대 예시", 200, false);
        var all = List.of(coral, excluded, pearl);
        assertEquals(List.of(pearl, coral), GiftNames.catalog(all, "", CosmeticDef::giftable));
        assertEquals(List.of(pearl, coral), GiftNames.catalog(all, "낚 싯", CosmeticDef::giftable));
        for (String query :
                List.of(" 산호 ", "산 호낚", "ROD_COR", "cosmetic/rod_cor", "harbor:cosmetic/rod_cor")) {
            assertEquals(List.of(coral), GiftNames.catalog(all, query, CosmeticDef::giftable));
        }
        assertTrue(GiftNames.catalog(all, "rod", item -> false).isEmpty());
        assertTrue(GiftNames.catalog(all, "/선물", CosmeticDef::giftable).isEmpty());
    }

    @Test
    void selectingAnItemDoesNotAuthorizeAPriceOrProductChange() {
        var quote = new ShopPurchases.Gift(sailor, coral, UuidV7.next());
        assertTrue(quote.current(Optional.of(coral), CosmeticDef::giftable));
        assertFalse(quote.current(Optional.empty(), CosmeticDef::giftable));
        assertFalse(quote.current(Optional.of(coral), item -> false));
        for (var changed :
                List.of(
                        product("rod_coral", "산호 낚싯대", 601, true),
                        product("rod_coral", "산호 낚싯대", 599, true),
                        product("other", "산호 낚싯대", 600, true),
                        product("rod_coral", "다른 이름", 600, true),
                        product("rod_coral", "산호 낚싯대", 600, false))) {
            assertFalse(quote.current(Optional.of(changed), item -> true));
        }
    }

    @Test
    void recipientRevalidationRejectsReassignedOrUnavailableAccounts() {
        var quote = new ShopPurchases.Gift(sailor, coral, UuidV7.next());
        assertTrue(quote.sameRecipient(Optional.of(sailor)));
        assertTrue(quote.sameRecipient(Optional.of(new PlayerRef(sailor.uuid(), "seawind"))));
        assertFalse(quote.sameRecipient(Optional.empty()));
        assertFalse(
                quote.sameRecipient(Optional.of(new PlayerRef(UUID.randomUUID(), sailor.name()))));
        assertFalse(quote.sameRecipient(Optional.of(new PlayerRef(sailor.uuid(), "Changed"))));
    }

    @Test
    void nicknameRequiresTheSamePriceAndValidCurrentRules() {
        var rule = new NameChange(500, 2, 12);
        var quote = new ShopPurchases.Name("바다별", rule, UuidV7.next());
        assertTrue(quote.current(rule));
        assertFalse(quote.current(new NameChange(550, 2, 12)));
        assertFalse(quote.current(new NameChange(500, 4, 12)));
        assertFalse(new ShopPurchases.Name("바 다", rule, UuidV7.next()).current(rule));
    }

    @Test
    void changingCatalogAndLedgerSizesClampTheCurrentPage() {
        assertEquals(new ShopDialog.Page(0, 1, 0, 0), ShopDialog.Page.of(0, 3, 6));
        assertEquals(new ShopDialog.Page(0, 1, 0, 6), ShopDialog.Page.of(6, 1, 6));
        assertEquals(new ShopDialog.Page(1, 2, 6, 7), ShopDialog.Page.of(7, 17, 6));
        assertEquals(new ShopDialog.Page(0, 2, 0, 5), ShopDialog.Page.of(10, -1, 5));
        assertEquals(new ShopDialog.Page(1, 2, 5, 10), ShopDialog.Page.of(10, 1, 5));
    }

    @Test
    void festivalProgressDoesNotOverflowOrReportAnEarlyGoal() {
        assertEquals(0, ShopInformation.progress(0, 0));
        assertEquals(33, ShopInformation.progress(1, 3));
        assertEquals(99, ShopInformation.progress(Long.MAX_VALUE - 1, Long.MAX_VALUE));
        assertEquals(100, ShopInformation.progress(Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(100, ShopInformation.progress(200, 100));
    }
}
