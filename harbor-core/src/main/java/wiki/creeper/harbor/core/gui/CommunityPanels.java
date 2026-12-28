package wiki.creeper.harbor.core.gui;

import static wiki.creeper.harbor.core.gui.PanelCanvas.*;

final class CommunityPanels {
    private CommunityPanels() {}

    static String draw(PanelCanvas c) {
        return switch (c.page) {
            case FRIENDS -> {
                if (c.count(36, 44) == 0) c.text(88, 103, 154, c.title, TEAL);
                yield c.label("friends");
            }
            case REQUESTS, BLOCKED -> {
                boolean blocked = c.page == InventoryPage.BLOCKED;
                int n = c.count(0, 44);
                String label = blocked ? c.label("blocked") : c.label("requests");
                if (n <= 4) {
                    c.band(0, label + "    " + n + c.label("people"));
                    String[] icons =
                            blocked
                                    ? new String[] {"name_tag", "quick_social"}
                                    : new String[] {
                                        "quick_social", "quick_creeper", "quick_nautilus"
                                    };
                    int j = 0;
                    for (int i = 0; i < 45; i++)
                        if (c.has(i))
                            c.badge(i, 52, 34, icons[j++ % icons.length], c.name(i), false);
                }
                if (c.count(36, 44) == 0)
                    c.note(103, blocked ? c.label("unblock_hint") : c.label("request_hint"));
                yield label;
            }
            case EMOTES -> {
                c.band(0, c.label("emote_hint"));
                c.btn(c.bottom + 5, 34, "a", c.label("return"));
                c.btn(c.bottom + 3, 32, "b", c.label("clear"));
                yield c.label("emote");
            }
            case SHIPS -> {
                c.band(0, c.label("ship_hint"));
                int w = c.count(9, 17) > 4 ? 16 : 32;
                for (int i = 9; i < 18; i++)
                    if (c.has(i)) {
                        c.box(i, c.selected(i) ? "a" : "card", w);
                        c.text(x(i), 66, w, c.name(i), INK);
                    }
                yield c.label("ships");
            }
            case MANAGE -> {
                c.band(0, c.label("ship_upgrades"));
                c.btn(22, 70, "a", c.label("deed"));
                yield c.title;
            }
            case TRADE -> {
                c.band(0, c.label("trade_hint"));
                if (c.count(18, 26) == 0) c.note(66, c.name(16));
                c.btn(38, 52, "a", c.name(38));
                c.btn(42, 52, "b", c.name(42));
                yield c.label("trade");
            }
            case WORKSHOP -> {
                for (int i : new int[] {10, 12, 14, 16, 28, 30, 32, 34})
                    if (c.has(i)) {
                        int top = i < 18 ? 23 : 59;
                        c.tile("card", x(i) - 16, top, 32, 34);
                        c.text(x(i), top + 7, 30, c.name(i), INK);
                        c.keep(i);
                    }
                c.box(37, "b", 16);
                c.note(103, c.label("workshop_hint"));
                yield c.label("workshop");
            }
            case ACCESS -> {
                c.guide(c.name(11));
                c.btn(11, 54, "a", c.label("access"));
                c.btn(15, 54, "b", c.label("flags"));
                c.btn(20, 34, "sm", c.label("builders"));
                c.btn(22, 34, "sm", c.label("bans"));
                c.btn(24, 34, "sm", c.label("visitors"));
                c.btn(31, 70, "d", c.label("return"));
                yield c.label("access_title");
            }
            case BUILDERS, BANS -> {
                boolean bans = c.page == InventoryPage.BANS;
                c.band(0, c.title);
                c.arrows();
                c.btn(47, 44, "b", c.label("previous"));
                c.btn(51, 44, "a", bans ? c.label("register") : c.label("add_builder"));
                yield bans ? c.label("bans") : c.label("builders");
            }
            case GUESTBOOK -> {
                c.band(0, c.title);
                c.arrows();
                c.btn(49, 92, "d", c.label("write"));
                yield c.label("guestbook");
            }
            case ACTIVITY -> {
                c.guide(c.lore(4, 0));
                c.btn(22, 104, "sm", c.name(22));
                c.btn(31, 70, "a", c.label("dock"));
                yield c.label("activity");
            }
            case PROGRESS -> {
                c.guide(c.name(4));
                for (int i : new int[] {11, 13, 15, 20, 22, 24})
                    c.btn(i, 34, c.selected(i) ? "a" : "sm", c.name(i));
                c.box(31, "a", 16);
                c.btn(40, 70, "d", c.label("return"));
                yield c.title;
            }
            case CATCH, CAST -> {
                c.box(0, "sm", 16);
                c.box(8, "sm", 16);
                c.btn(2, 32, c.page == InventoryPage.CATCH ? "a" : "b", c.label("catch"));
                c.btn(4, 32, c.page == InventoryPage.CAST ? "a" : "b", c.label("cast"));
                c.btn(6, 32, "b", c.label("numbers"));
                c.note(49, c.label("effects_hint"));
                c.grid(18, 35);
                c.btn(48, 34, "b", c.label("standard"));
                c.btn(50, 34, "a", c.label("stop_all"));
                yield c.page == InventoryPage.CATCH
                        ? c.label("catch_title")
                        : c.label("cast_title");
            }
            case RANKING -> {
                c.box(0, "b", 16);
                c.box(8, "b", 16);
                InventoryPanels.leagues(c);
                c.arrows();
                c.btn(48, 34, "a", c.label("rank"));
                c.btn(50, 34, "b", c.label("refresh_time"));
                yield c.title;
            }
            case HALL -> {
                for (int i = 1; i <= 7; i++) c.box(i, c.selected(i) ? "a" : "b", 16);
                c.arrows();
                c.btn(47, 34, "b", c.label("last_season"));
                c.btn(51, 34, "b", c.label("next_season"));
                yield c.title;
            }
            case DAY -> {
                c.guide(c.has(4) ? c.name(4) : c.label("day"));
                if (c.count(9, 17) == 1) c.btn(13, 84, "card", c.name(13));
                c.arrows();
                c.btn(22, 70, "a", c.label("calendar"));
                yield c.title;
            }
            case ISLAND -> {
                c.band(0, c.label("island_hint"));
                for (int i : new int[] {10, 13, 16, 19, 22, 25})
                    c.btn(i, 52, i == 10 ? "a" : "card", c.name(i));
                c.note(85, c.label("island_lock"));
                yield c.label("island");
            }
            case EDIT_TANK -> {
                c.band(0, c.value(0, ""));
                c.btn(11, 70, "a", c.name(11));
                c.btn(15, 70, "sm", c.name(15));
                c.btn(22, 70, "sm", c.name(22));
                yield c.title;
            }
            case THEME -> {
                c.band(0, c.label("theme_hint"));
                for (int i = 9; i < c.bottom; i++)
                    c.btn(i, 52, c.selected(i) ? "a" : "sm", c.name(i));
                c.btn(c.bottom + 4, 70, "sm", c.name(c.bottom + 4));
                yield c.label("theme");
            }
            case FLAGS -> {
                c.band(0, c.label("visitor_hint"));
                String[] ls = {c.label("door"), c.label("switch"), c.label("music")};
                for (int i = 0; i < 3; i++) {
                    int s = 11 + i * 2;
                    c.btn(s, 34, "sm", "");
                    c.text(x(s) - 7, 49, 18, ls[i], INK);
                    c.sprite(
                            Boolean.parseBoolean(c.value(s, "false")) ? "switch1" : "switch0",
                            x(s) + 2,
                            44);
                }
                c.btn(22, 70, "a", c.label("access_back"));
                yield c.label("flags_title");
            }
            case NEW_QUEST -> {
                if (c.count(9, 16) == 0) c.text(79, 49, 136, c.label("type_hint"), BROWN);
                c.box(17, "b", 16);
                yield c.label("type");
            }
            case STATUS -> {
                c.box(6, "b", 16);
                c.box(8, "d", 16);
                if (c.count(18, 26) == 0) c.note(66, c.label("status_hint"));
                c.arrows();
                yield c.title;
            }
            case ADMIN -> {
                c.text(117, 31, 93, c.label("admin_tabs"), TEAL);
                c.footer(c.label("admin_select"));
                yield c.title;
            }
            case EDIT_LIST -> {
                if (c.count(36, 44) == 0) c.note(103, c.label("edit_hint"));
                c.box(45, "a", 16);
                c.box(48, "b", 16);
                c.box(50, "b", 16);
                yield c.title;
            }
            case EDIT -> {
                if (c.count(18, 35) == 0)
                    c.text(
                            88,
                            75,
                            152,
                            c.label("objective_count")
                                    + "  "
                                    + Math.max(0, c.count(9, 35) - 1)
                                    + c.label("add_objective"),
                            TEAL);
                c.text(132, 103, 60, c.label("reward_items"), TEAL);
                c.btn(45, 16, "b", c.label("index"));
                c.btn(47, 34, "b", c.label("preview"));
                c.btn(49, 34, "a", c.label("save"));
                c.btn(51, 34, "b", c.label("undo"));
                c.btn(53, 16, "b", c.label("delete"));
                yield c.title;
            }
            case OBJECTIVE -> {
                if (c.count(9, 17) == 0) {
                    c.tile("sm", 8, 41, 160, 16);
                    c.text(88, 49, 150, c.name(0), INK);
                }
                if (c.count(18, 26) == 0) c.note(66, c.label("requirements_hint"));
                for (int i : new int[] {27, 29, 30, 35}) c.box(i, "b", 16);
                yield c.label("objective");
            }
            case REQUIRES -> {
                c.box(4, "a", 16);
                c.arrows();
                if (c.count(19, 26) == 0) c.text(96, 66, 130, c.label("prerequisites"), TEAL);
                yield c.label("requires");
            }
            default -> c.title;
        };
    }
}
