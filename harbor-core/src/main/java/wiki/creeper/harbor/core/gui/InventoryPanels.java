package wiki.creeper.harbor.core.gui;

import static wiki.creeper.harbor.core.gui.PanelCanvas.*;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;

/** Presentation only. Original menu entries own all data, tooltips and actions. */
final class InventoryPanels {
    private InventoryPanels() {}

    static Component render(InventoryPage page, Inventory inventory, Component title) {
        return render(new PanelCanvas(page, inventory, title));
    }

    static Component render(PanelCanvas c) {
        var page = c.page;
        String caption =
                switch (page) {
                    case CATALOG ->
                            CatalogPanels.draw(c, c.menu == null ? "" : c.menu.artworkKey());
                    case FISHING -> {
                        String[] labels = {
                            c.label("direction"), c.label("result"), c.label("intensity")
                        };
                        for (int i = 0; i < 3; i++) {
                            int slot = 11 + 2 * i, xx = x(slot);
                            c.tile("card", xx - 17, 23, 34, 34);
                            boolean active = slot == 11 || c.selected(slot);
                            if (active) c.tile("a", xx - 15, 39, 30, 15);
                            else c.tile("b", xx - 16, 41, 32, 16);
                            c.text(xx, 31, 31, labels[i], INK);
                            c.text(
                                    xx,
                                    active ? 46 : 49,
                                    28,
                                    c.name(slot).replaceFirst("^.*[:：] *", ""),
                                    PAPER);
                            c.cover(slot, xx - 17, 23, 34, 34);
                        }
                        c.btn(22, 92, "d", c.label("shader"));
                        yield c.label("fishing");
                    }
                    case BAIT -> {
                        c.guide(c.name(4));
                        for (int i = 9; i < c.bottom; i++) if (c.selected(i)) c.box(i, "a", 16);
                        c.btn(c.bottom + 4, 70, "b", c.label("remove_bait"));
                        yield c.label("bait");
                    }
                    case ENCHANT, DAILY, WEEKLY, COLLECT, PET, AIRSHIP, DETAIL -> choices(c);
                    case TRAP -> {
                        c.grid(0, 44);
                        c.btn(45, 16, "b", c.label("info"));
                        c.button(47, c.label("add_bait"));
                        c.btn(49, 32, "a", c.label("harvest"));
                        c.button(51, c.label("expand"));
                        c.btn(53, 16, "b", c.label("retrieve"));
                        yield c.label("trap");
                    }
                    case ROD -> {
                        c.tile("d", 8, 22, 160, 16);
                        c.text(88, 31, 152, c.label("parts_hint"), PAPER);
                        c.hide(4);
                        String[] part = {c.label("line"), c.label("float"), c.label("reel")};
                        String[] icons = {"string", "red_dye", "iron_nugget"};
                        for (int i = 0; i < 3; i++)
                            c.badge(11 + i * 2, 40, 32, icons[i], part[i], false);
                        c.grid(28, 34);
                        c.grid(37, 43);
                        yield c.label("rod");
                    }
                    case FISH -> {
                        c.tile("card", 8, 23, 160, 34);
                        c.text(88, 31, 152, c.title, INK);
                        c.text(88, 46, 152, c.value(1, ""), TEAL);
                        c.box(22, "d", 36);
                        c.btn(29, 56, "a", c.label("habitat"));
                        c.btn(33, 56, "b", c.label("leagues"));
                        c.tile("sm", 8, 95, 160, 16);
                        c.text(88, 103, 150, c.value(2, c.lore(33, 0)), INK);
                        c.btn(49, 70, "a", c.label("list"));
                        yield c.label("fish");
                    }
                    case FORGE, QUENCH, UPGRADE, VAULT, EXCHANGE, ORES -> forge(c);
                    case VOYAGE -> {
                        c.band(0, c.label("voyage_hint") + "   " + c.value(0, "") + " / 6");
                        c.btn(22, 100, "sm", c.name(22));
                        c.button(30, c.label("stop"));
                        c.btn(32, 32, "a", c.label("close"));
                        yield c.label("voyage");
                    }
                    case ROUTES -> {
                        c.band(0, c.label("routes_hint"));
                        c.note(66, c.label("routes_check"));
                        c.btn(31, 52, "a", c.label("notebook"));
                        yield c.label("routes");
                    }
                    case NOTES -> {
                        c.band(0, c.label("notes_hint"));
                        if (c.count(27, 35) == 0) c.note(85, c.label("notes_unlock"));
                        c.btn(40, 70, "a", c.label("practice"));
                        yield c.label("notes");
                    }
                    case DRILL -> {
                        c.guide(c.name(4));
                        for (int i : new int[] {12, 13, 14, 21, 22, 23, 30, 31, 32}) {
                            if (c.type(i) == Material.OAK_PLANKS) c.btn(i, 16, "a", "");
                            else c.box(i, "b", 16);
                        }
                        c.text(29, 66, 50, c.label("unsafe"), BROWN);
                        c.text(146, 66, 50, c.label("safe"), TEAL);
                        c.note(103, c.label("drill_hint"));
                        yield c.title;
                    }
                    case DEPARTURES -> {
                        for (int i = 0; i < 9; i++) c.box(i, "d", 16);
                        if (c.count(36, 44) == 0) c.note(103, c.title);
                        c.arrows();
                        c.btn(49, 92, "d", c.label("refresh"));
                        yield c.label("departures");
                    }
                    case BRANCH -> {
                        c.guide(c.label("branch_hint"));
                        c.btn(11, 56, "a", c.name(11));
                        c.btn(15, 56, "b", c.name(15));
                        c.note(66, c.title);
                        yield c.label("branch");
                    }
                    case RESIDENTS, RESIDENT_PROFILE -> ResidentPanels.draw(c);
                    case QUESTS -> {
                        for (int row = 0; row < 5; row++) {
                            int first = row * 9;
                            if (!c.has(first)) continue;
                            c.tile("card", 8, y(first) - 8, 160, 16);
                            c.text(78, y(first), 101, c.value(first + 1, c.name(first)), INK);
                            c.text(147, y(first), 37, c.value(first + 2, ""), TEAL);
                            for (int i = first; i < first + 9; i++) c.keep(i);
                            var owner = c.menu;
                            if (owner != null) owner.extendRow(first);
                        }
                        c.arrows();
                        String tab = c.value(0, "");
                        yield tab.isEmpty() ? c.title : c.label("quests") + "  ·  " + tab;
                    }
                    case CHRONICLE -> {
                        if (c.count(9, 17) == 0) c.note(49, c.label("story_hint"));
                        c.footer(c.value(0, ""));
                        yield c.label("chronicle");
                    }
                    case RECORDS -> {
                        c.guide(c.label("record_hint"));
                        c.grid(9, 44);
                        c.arrows();
                        c.text(88, 121, 120, c.label("pick") + "   " + c.value(0, ""), TEAL);
                        yield c.label("records");
                    }
                    case RECORD -> {
                        leagues(c);
                        c.btn(13, 74, "a", c.label("first") + "   " + c.value(1, "-"));
                        c.btn(21, 34, "sm", c.label("second") + " " + c.value(2, "-"));
                        c.btn(23, 34, "sm", c.label("third") + " " + c.value(3, "-"));
                        c.arrows();
                        c.btn(40, 94, "d", c.value(0, c.name(40)));
                        yield c.title;
                    }
                    case MILESTONES -> {
                        c.btn(0, 16, "d", c.label("total"));
                        c.btn(9, 16, "d", c.label("season"));
                        c.btn(18, 16, "d", c.label("record"));
                        for (int i = 1; i < c.bottom; i++) {
                            if (i % 9 != 0 && c.selected(i)) c.box(i, "a", 16);
                        }
                        c.arrows();
                        c.note(85, c.label("reward_hint"));
                        yield c.label("milestones");
                    }
                    case USES -> {
                        c.band(0, c.title);
                        c.text(34, 66, 16, c.label("cook"), INK);
                        c.text(52, 66, 16, c.label("craft"), INK);
                        c.text(88, 66, 46, c.label("neighbor"), INK);
                        c.text(124, 66, 16, c.label("delivery"), INK);
                        c.text(142, 66, 16, c.label("sell"), INK);
                        c.btn(31, 70, "a", c.name(31));
                        yield c.label("uses");
                    }
                    case EXHIBIT -> {
                        c.tile("d", 8, 22, 160, 16);
                        c.text(88, 31, 150, c.title, PAPER);
                        c.hide(4);
                        String[] fish = {"cod", "salmon", "pufferfish", "tropical_fish"};
                        for (int i = 0; i < 4; i++) {
                            int slot = 10 + 2 * i;
                            boolean known = c.selected(slot);
                            c.badge(
                                    slot,
                                    40,
                                    32,
                                    fish[i],
                                    known ? c.label("registered") : c.label("unregistered"),
                                    known);
                        }
                        if (c.has(40)) c.btn(40, 92, "sm", c.name(40));
                        if (c.count(32, 35) == 0)
                            c.text(125, 85, 78, c.label("exhibit_record"), TEAL);
                        if (!c.has(40)) c.note(103, c.label("exhibit_hint"));
                        yield c.label("exhibit");
                    }
                    case TANK -> {
                        c.band(0, c.value(0, ""));
                        for (int i = 9; i < c.bottom; i++) c.btn(i, 70, "sm", c.name(i));
                        c.btn(c.bottom + 4, 92, "a", c.name(c.bottom + 4));
                        yield c.title;
                    }
                    case DONATE, CARGO -> {
                        c.grid(0, c.size - 1);
                        yield c.title;
                    }
                    case MARKET -> {
                        c.guide(c.label("market_hint"));
                        c.grid(9, 44);
                        c.arrows();
                        if (c.has(49)) c.btn(49, 70, "a", c.name(49));
                        else c.note(121, c.value(0, ""));
                        yield c.label("market") + "   " + c.value(0, "");
                    }
                    case LEDGER -> {
                        c.btn(3, 32, c.value(1, "").equals("gold") ? "a" : "b", c.label("gold"));
                        c.btn(5, 32, c.value(1, "").equals("gold") ? "b" : "a", c.label("scales"));
                        c.footer(c.label("transactions") + "   " + c.value(0, ""));
                        yield c.label("ledger");
                    }
                    case WANTED -> {
                        c.guide(c.name(4));
                        c.arrows();
                        c.button(47, c.label("write"));
                        c.btn(49, 34, "a", c.label("auction_list"));
                        c.button(51, c.label("remove_post"));
                        yield c.label("wanted");
                    }
                    case CRAFT, TITLES, PICK_FISH, FURNITURE -> {
                        String label =
                                switch (page) {
                                    case CRAFT -> c.label("craft_select");
                                    case PICK_FISH -> c.label("catalog");
                                    case TITLES -> c.label("titles");
                                    default -> c.label("furniture");
                                };
                        c.footer(label + "   " + c.value(0, ""));
                        if (page == InventoryPage.PICK_FISH) c.grid(0, Math.min(c.bottom - 1, 35));
                        yield c.title;
                    }
                    case SELL -> {
                        c.grid(0, 44);
                        String[] labels = {
                            c.label("deposit"),
                            c.label("guide"),
                            c.label("sell"),
                            c.label("retrieve"),
                            c.label("close")
                        };
                        for (int i = 0; i < 5; i++) {
                            int s = 45 + i * 2, w = (i == 0 || i == 4) ? 16 : 32;
                            c.tile(i == 2 ? "a" : "b", x(s) - w / 2, 113, w, 16);
                            c.text(x(s), 121, w - 3, labels[i], PAPER);
                            c.hide(s);
                        }
                        yield c.label("sale");
                    }
                    default -> CommunityPanels.draw(c);
                };
        return c.finish(caption);
    }

    static void leagues(PanelCanvas c) {
        for (int s = 3; s <= 5; s++)
            if (c.has(s)) {
                String t = c.name(s).replace("▶", "").strip();
                c.btn(
                        s,
                        16,
                        c.selected(s) ? "a" : "b",
                        t.contains(c.label("all"))
                                ? c.label("all")
                                : t.contains(c.label("league_one"))
                                        ? c.label("league_one")
                                        : t.contains(c.label("league_two"))
                                                ? c.label("league_two")
                                                : t);
            }
    }

    private static String forge(PanelCanvas c) {
        String[] tabs = {
            c.label("forge"),
            c.label("vault"),
            c.label("upgrade"),
            c.label("exchange"),
            c.label("ores")
        };
        int current =
                switch (c.page) {
                    case VAULT -> 1;
                    case UPGRADE -> 2;
                    case EXCHANGE -> 3;
                    case ORES -> 4;
                    default -> 0;
                };
        for (int i = 0; i < 5; i++)
            c.btn(45 + 2 * i, i == 0 || i == 4 ? 16 : 32, i == current ? "a" : "b", tabs[i]);
        String stones = c.value(0, ""), high = c.value(1, "");
        c.hide(4);
        return switch (c.page) {
            case QUENCH -> {
                c.hero("ore_5", c.label("gem") + c.value(3, ""), c.label("gem_hint"));
                c.badge(20, 59, 50, "ore_5", c.label("keep"), true);
                c.badge(24, 59, 50, "stone", c.label("material"), false);
                c.tile("sm", 8, 96, 160, 15);
                c.text(88, 103, 150, c.label("quench_hint"), INK);
                yield c.label("quench");
            }
            case UPGRADE -> {
                c.band(0, c.label("gear") + "    " + c.value(9, ""));
                c.box(13, "d", 32);
                c.btn(
                        20,
                        46,
                        "a",
                        c.type(20) == Material.NETHER_STAR
                                ? c.name(20)
                                : (c.value(10, "").equals("true")
                                        ? c.label("confirm")
                                        : c.label("enhance")));
                c.btn(24, 46, "b", c.name(24));
                c.btn(22, 160, "sm", c.name(22));
                c.tile("sm", 8, 95, 160, 16);
                c.text(
                        88,
                        103,
                        152,
                        c.label("stones")
                                + "  "
                                + stones
                                + c.label("high")
                                + "  "
                                + high
                                + c.label("unit"),
                        INK);
                yield c.label("tools");
            }
            case VAULT -> {
                c.band(0, c.label("crush_hint"));
                c.btn(30, 32, "a", c.label("convert"));
                if (!c.has(10)) c.btn(22, 100, "sm", c.name(22));
                for (int i = 33; i <= 35; i++) c.box(i, c.selected(i) ? "a" : "d", 16);
                yield c.label("vault_title");
            }
            case EXCHANGE -> {
                c.hero(
                        "shard",
                        c.label("shards") + "  " + c.value(4, "") + c.label("unit"),
                        c.label("exchange_hint"));
                for (int i = 19; i <= 24; i++) c.text(x(i), 85, 17, c.value(i, ""), INK);
                c.tile("sm", 8, 95, 160, 16);
                c.text(88, 103, 154, c.label("exchange_check"), INK);
                yield c.label("exchange_title");
            }
            case ORES -> {
                c.band(0, c.label("collected") + "    " + c.value(5, "") + " / 16");
                c.note(
                        103,
                        c.label("hits")
                                + "   "
                                + c.value(6, "")
                                + c.label("broken")
                                + "   "
                                + c.value(7, "")
                                + c.label("times"));
                yield c.label("ore_title");
            }
            default -> {
                c.band(
                        0,
                        c.label("stone_count")
                                + "   "
                                + stones
                                + "     "
                                + c.label("high_count")
                                + "   "
                                + high
                                + "     "
                                + c.label("essence")
                                + "   "
                                + c.value(2, ""));
                c.box(13, "card", 50);
                if (c.has(22)) c.btn(22, 100, "sm", c.name(22));
                else if (c.has(13)) {
                    c.tile("sm", 45, 59, 86, 16);
                    c.text(88, 66, 78, c.name(13), INK);
                }
                c.btn(29, 52, "a", c.label("hammer"));
                c.btn(33, 52, "b", c.name(33));
                if (!c.has(40))
                    c.note(103, c.has(13) ? c.label("forge_hint") : c.label("choose_ore"));
                yield c.label("forge_title");
            }
        };
    }

    private static String choices(PanelCanvas c) {
        var page = c.page;
        String heading =
                switch (page) {
                    case ENCHANT -> c.label("enchant");
                    case DETAIL -> c.label("detail");
                    case DAILY -> c.label("daily");
                    case WEEKLY -> c.label("weekly");
                    case COLLECT -> c.label("collect");
                    case PET -> c.label("pet");
                    default -> c.label("airship");
                };
        String icon =
                switch (page) {
                    case ENCHANT -> "quick_rod";
                    case DETAIL -> "quick_quill";
                    case DAILY -> "clock_12";
                    case WEEKLY -> "quick_calendar";
                    case COLLECT -> "quick_book";
                    case PET -> "bone";
                    default -> "compass_16";
                };
        c.hero(
                icon,
                page == InventoryPage.ENCHANT ? c.label("equipped") : c.title,
                c.value(100, c.lore(13, 0)));
        boolean request =
                page == InventoryPage.DAILY
                        || page == InventoryPage.WEEKLY
                        || page == InventoryPage.COLLECT;
        int n = c.count(18, 44);
        if (page == InventoryPage.DETAIL) {
            c.note(66, c.value(1, c.value(101, "")));
            if (n <= 3) {
                c.sprite("empty", 29, 98);
                int filled = Integer.parseInt(c.value(2, "0"));
                if (filled > 0) c.sprite("fill" + filled, 29, 98);
            }
        }
        int pos = 0;
        for (int i = 18; i < 45; i++) {
            if (!c.has(i)) continue;
            String label = c.name(i).replaceFirst("^\\[[^]]+\\] *", "").strip();
            if (n > 4 || (page == InventoryPage.AIRSHIP && n > 3)) {
                c.btn(i, 34, request || pos == 0 ? "a" : "card", label);
            } else if (page == InventoryPage.DETAIL) {
                c.btn(i, n > 2 ? 34 : 58, pos == 0 ? "a" : "sm", label);
            } else {
                String[] keys =
                        switch (page) {
                            case ENCHANT -> new String[] {"enchanted_book"};
                            case PET -> new String[] {"lead", "heart_of_the_sea", "name_tag"};
                            case AIRSHIP ->
                                    new String[] {"lily_pad", "quick_pier", "coral_fragment"};
                            case WEEKLY ->
                                    new String[] {"quick_rod", "quick_scale", "tropical_fish"};
                            case COLLECT -> new String[] {"tropical_fish", "pufferfish", "cod"};
                            default -> new String[] {"quick_fish", "cod", "salmon"};
                        };
                int top =
                        (i >= 36 || (page == InventoryPage.AIRSHIP && n == 3 && i >= 27)) ? 86 : 68;
                String k = keys[pos % keys.length];
                if (top == 86 && page != InventoryPage.PET && page != InventoryPage.AIRSHIP)
                    top = 68;
                boolean first = (page == InventoryPage.AIRSHIP && n == 3) ? i == 29 : pos == 0;
                c.badge(
                        i,
                        top,
                        page == InventoryPage.ENCHANT && n <= 2
                                ? 44
                                : page == InventoryPage.PET || page == InventoryPage.AIRSHIP
                                        ? 32
                                        : 34,
                        k,
                        label,
                        request || first);
            }
            pos++;
        }
        if (c.has(46) || c.has(52)) {
            c.box(46, "b", 16);
            c.box(52, "b", 16);
            c.btn(49, 70, "d", c.value(0, ""));
        } else if (page == InventoryPage.ENCHANT || page == InventoryPage.DETAIL)
            c.btn(49, 70, "b", page == InventoryPage.ENCHANT ? c.label("cancel") : c.label("list"));
        else if (page != InventoryPage.PET && page != InventoryPage.AIRSHIP)
            c.band(5, c.label("guild") + "   " + heading);
        return heading;
    }
}
