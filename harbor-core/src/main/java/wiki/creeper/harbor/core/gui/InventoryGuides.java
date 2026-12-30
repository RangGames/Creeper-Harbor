package wiki.creeper.harbor.core.gui;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;

/**
 * Reuse the same stable screen identifiers as the inventory layouts and catalog. Never infer use
 * from a displayed title or the text of a command. Menus sharing a layout for different activities
 * can opt in explicitly with {@link Menu#guide}.
 */
final class InventoryGuides {
    private InventoryGuides() {}

    static @Nullable GuideTopic lookup(@Nullable InventoryPage page, String key) {
        if (page == null) return catalog(key);
        return switch (page) {
            case VOYAGE -> GuideTopic.TUTORIAL;
            case BAIT -> GuideTopic.BAIT;
            case ROD, ENCHANT -> GuideTopic.ROD;
            case TRAP -> GuideTopic.TRAPS;
            case FORGE, QUENCH, UPGRADE, VAULT, EXCHANGE, ORES -> GuideTopic.FORGE;
            case MILESTONES -> GuideTopic.COLLECTION;
            case RECORDS, RECORD -> GuideTopic.RECORDS;
            case TANK, EDIT_TANK, PICK_FISH, THEME -> GuideTopic.SHOWCASE;
            case USES -> GuideTopic.USES;
            case EXHIBIT -> GuideTopic.EXHIBIT;
            case CHRONICLE -> GuideTopic.CHRONICLE;
            case SHIPS, MANAGE, CARGO -> GuideTopic.SHIPS;
            case TRADE -> GuideTopic.TRADE;
            case AIRSHIP -> GuideTopic.AIRSHIP;
            case NOTES, DRILL -> GuideTopic.FIELD_NOTES;
            case MARKET -> GuideTopic.MARKET;
            case WANTED -> GuideTopic.AUCTION;
            case CRAFT -> GuideTopic.CRAFTING;
            case ROUTES -> GuideTopic.TODAY;
            case DAILY, WEEKLY, COLLECT -> GuideTopic.REQUESTS;
            case RESIDENTS, RESIDENT_PROFILE -> GuideTopic.RESIDENTS;
            case DEPARTURES -> GuideTopic.CREW;
            case FRIENDS, REQUESTS, BLOCKED -> GuideTopic.FRIENDS;
            case GUESTBOOK -> GuideTopic.VISITS;
            case RANKING, HALL -> GuideTopic.RANKINGS;
            case TITLES -> GuideTopic.TITLES;
            case CATALOG -> catalog(key);
            default -> null;
        };
    }

    private static @Nullable GuideTopic catalog(String key) {
        return switch (key) {
            case "DayBook#open" -> GuideTopic.TODAY;
            case "AquariumMenu#open" -> GuideTopic.AQUARIUM;
            case "MailMenu#show", "LetterMenu#show" -> GuideTopic.MAIL;
            case "WorldCommands#openChart", "SailingMap#open" -> GuideTopic.CHART;
            case "MealOrders#open", "KitchenShelf#notebook" -> GuideTopic.KITCHEN;
            case "FishUses#ingredientMenu" -> GuideTopic.USES;
            case "ProfileMenu#show" -> GuideTopic.PROFILE;
            case "TalkListMenu#show",
                    "TalkListMenu#prefsMenu",
                    "TalkListMenu#showOpen",
                    "TalkListMenu#showPicker",
                    "TalkOpenMenu#show",
                    "TalkOpenMenu#members",
                    "TalkOpenMenu#member",
                    "TalkOpenMenu#bans",
                    "TalkOpenMenu#pickFriend" ->
                    GuideTopic.TALK;
            case "ShopMenus#openShop" -> GuideTopic.SHOP;
            case "ShopMenus#openWardrobeHub", "ShopMenus#openWardrobeList", "DyeMenu#open" ->
                    GuideTopic.WARDROBE;
            case "ShopMenus#openTitles" -> GuideTopic.TITLES;
            case "ChestMenu#showChest" -> GuideTopic.TREASURE;
            case "PassMenu#open" -> GuideTopic.PASS;
            case "FortuneMenu#shuffle",
                    "FortuneMenu#pick",
                    "FortuneMenu#finished",
                    "FortuneMenu#pickRoom",
                    "FortuneMenu#pickFriend" ->
                    GuideTopic.FORTUNE;
            case "DockTool#choose", "DecorShop#openShop", "DecorShop#openPalette" ->
                    GuideTopic.BUILDING;
            default -> null;
        };
    }
}
