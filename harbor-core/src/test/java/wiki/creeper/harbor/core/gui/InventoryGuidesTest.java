package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.GuideTopic;

class InventoryGuidesTest {
    @Test
    void deployedScreensShareOneTopicAcrossPagesAndVariants() {
        for (var key : List.of("RecordsMenu#pick", "RecordsMenu#open"))
            assertEquals(
                    GuideTopic.RECORDS, InventoryGuides.lookup(InventoryPage.lookup(key), key));
        for (var key : List.of("TalkListMenu#show", "TalkOpenMenu#members", "TalkOpenMenu#show"))
            assertEquals(GuideTopic.TALK, InventoryGuides.lookup(InventoryPage.lookup(key), key));
        for (var key : List.of("MailMenu#show", "LetterMenu#show"))
            assertEquals(GuideTopic.MAIL, InventoryGuides.lookup(InventoryPage.lookup(key), key));
        for (var key : List.of("TitleMenu#open", "ShopMenus#openTitles"))
            assertEquals(GuideTopic.TITLES, InventoryGuides.lookup(InventoryPage.lookup(key), key));
        assertEquals(
                GuideTopic.WARDROBE, InventoryGuides.lookup(null, "ShopMenus#openWardrobeList"));
        assertEquals(
                GuideTopic.SHOP,
                InventoryGuides.lookup(InventoryPage.CATALOG, "ShopMenus#openShop"));
        assertEquals(
                GuideTopic.FORGE, InventoryGuides.lookup(InventoryPage.QUENCH, "ForgeMenu#<init>"));
        assertEquals(GuideTopic.TRAPS, InventoryGuides.lookup(InventoryPage.TRAP, ""));
    }

    @Test
    void adminChallengesAndIncidentalOrUnrecognizedScreensAreSilent() {
        for (var key :
                List.of(
                        "MacroGuard#challenge",
                        "QuestAdminMenu#list",
                        "QuestEditor#main",
                        "FishingPlayerCommands#settings",
                        "HarborGuide#open",
                        "EventCalendarMenu#open",
                        "Trade#show",
                        "경매장")) {
            assertNull(InventoryGuides.lookup(InventoryPage.lookup(key), key), key);
        }
    }
}
