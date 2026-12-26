package wiki.creeper.harbor.core.gui;

import org.jspecify.annotations.Nullable;

/** Opt-in inventory layouts. Keys are Menu.artworkKey values, except for explicit variants. */
public enum InventoryPage {
    FISHING("FishingPlayerCommands#settings"),
    BAIT("BaitMenu#open"),
    ENCHANT,
    TRAP("TrapMenu#open"),
    ROD("RodMenu#open"),
    FISH,
    FORGE,
    QUENCH,
    UPGRADE,
    VAULT,
    EXCHANGE,
    ORES,
    VOYAGE("FirstVoyage#book"),
    ROUTES("DayBook#routes"),
    NOTES("FieldNotes#open"),
    DRILL("FieldNotes#drill"),
    DEPARTURES("Departures#show"),
    BRANCH("DungeonPaths#open"),
    QUESTS("QuestBook#open"),
    DETAIL,
    DAILY,
    WEEKLY,
    COLLECT,
    CHRONICLE("ChronicleManager#open"),
    RECORDS("RecordsMenu#pick"),
    RECORD("RecordsMenu#open"),
    MILESTONES("MilestoneMenu#open"),
    USES("FishUses#open"),
    EXHIBIT("HarborExhibit#show"),
    TANK("DisplayCaseMenus#openTank"),
    MARKET("MarketBoard#show"),
    LEDGER("LedgerHistoryMenu#show"),
    WANTED("WantedBoard#show"),
    CRAFT("CraftManager#open"),
    SELL("SellMenu$Box"),
    DONATE("AquariumDonationFlow$DonationBox"),
    FRIENDS("FriendMenu#show"),
    REQUESTS("FriendMenu#requests"),
    BLOCKED("FriendMenu#blocked"),
    TITLES("TitleMenu#open"),
    PET,
    EMOTES("EmoteWheelScreen#pick"),
    SHIPS("ShipyardMenu#open"),
    MANAGE("ShipyardMenu#manage"),
    AIRSHIP,
    TRADE("MarineTrade#open"),
    WORKSHOP,
    CARGO("ShipCargo$Cargo"),
    ACCESS("HousingMenu#access"),
    BUILDERS,
    BANS,
    GUESTBOOK("PlotGuestbook#show"),
    ACTIVITY("DockDirectory#activity"),
    PROGRESS("HousingMenu#showProgress"),
    CATCH,
    CAST,
    RANKING("RankingMenu#open"),
    HALL("HallOfFameMenu#render"),
    DAY("EventCalendarMenu$View#day"),
    ISLAND("IslandStyle#choose"),
    EDIT_TANK("DisplayCaseMenus#openEditor"),
    PICK_FISH("DisplayCaseMenus#openFishPicker"),
    THEME("DisplayCaseMenus#openThemePicker"),
    FLAGS("HousingMenu#flagsMenu"),
    NEW_QUEST("NewQuestFlow#chooseType"),
    STATUS("QuestAdminMenu#quest"),
    ADMIN("QuestAdminMenu#list"),
    EDIT_LIST("QuestEditor#list"),
    EDIT("QuestEditor#main"),
    OBJECTIVE("ObjectiveEditor#open"),
    REQUIRES("RequirementsEditor#requires"),
    FURNITURE("FurnishingCommand#menu"),
    CATALOG,
    RESIDENTS,
    RESIDENT_PROFILE;

    private final String key;

    InventoryPage() {
        this("");
    }

    InventoryPage(String key) {
        this.key = key;
    }

    static @Nullable InventoryPage lookup(String key) {
        if (!key.isEmpty()) for (var page : values()) if (page.key.equals(key)) return page;
        return CatalogPanels.supports(key) ? CATALOG : null;
    }
}
