package wiki.creeper.harbor.mahjong;

import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.*;

final class BoutiqueControls {
    static final List<Build> CATALOG =
            List.of(
                    Build.SHELF,
                    Build.WALL,
                    Build.POT,
                    Build.BOOK,
                    Build.TREE,
                    Build.LAMP,
                    Build.LOTUS,
                    Build.CHAIR,
                    Build.PAPER);

    enum Tab {
        SHOP,
        BUILD,
        RACK,
        OVEN,
        RESEARCH,
        OFFICE,
        REPORT,
        RANK,
        EXIT,
        ROOMS,
        HELP,
        SETTINGS
    }

    static final class View {
        int page, office;
        final UUID owner;
        int scale, token;
        boolean wide;
        boolean tutorial = true;
        boolean menu = true;
        final Set<Integer> actions = new HashSet<>();
        int room;
        Tab tab = Tab.SHOP;
        int rack, slot;
        Build brush = Build.SHELF;
        boolean erase, confirmWaste;
        Phase drawn = Phase.WAIT;
        final Map<Integer, Integer> invites = new HashMap<>();

        View(UUID owner) {
            this.owner = owner;
        }
    }

    static Shop shop(BakeryGame game, View v) {
        return Objects.requireNonNull(game.shops.get(v.owner));
    }

    static int members(BakeryGame g) {
        int hash = g.last;
        for (Shop s : g.shops.values()) hash = 31 * hash + Objects.hash(s.name, s.site);
        return hash;
    }

    static boolean host(BakeryGame g, View v) {
        return g.shops.keySet().iterator().next().equals(v.owner);
    }

    static String won(long n) {
        return String.format(Locale.ROOT, "%,d원", n);
    }

    static boolean active(BakeryGame g, View v) {
        return g.phase != Phase.WAIT
                && g.phase != Phase.SITE
                && g.phase != Phase.END
                && !shop(g, v).out;
    }

    static void act(View v, BakeryGame g, int k, boolean right) {
        Shop s = shop(g, v);
        if (g.phase == Phase.WAIT) {
            if (k == 22 && host(g, v)) g.start();
            else if (k >= 29 && k <= 33 && host(g, v)) g.last = 12 + (k - 29) * 6;
            return;
        }
        if (g.phase == Phase.END || s.out) {
            if (k == 50 || k == 51) v.tab = k == 50 ? Tab.REPORT : Tab.RANK;
            return;
        }
        if (g.phase == Phase.SITE) {
            if (k >= 18 && k < 30) g.choose(s, k - 18);
            return;
        }
        if (k >= 45) {
            v.tab =
                    switch (k) {
                        case 46 -> Tab.BUILD;
                        case 47 -> Tab.OVEN;
                        case 48 -> Tab.RESEARCH;
                        case 49 -> Tab.OFFICE;
                        case 50 -> Tab.REPORT;
                        case 51 -> Tab.RANK;
                        default -> Tab.SHOP;
                    };
            if (k == 52 && (g.phase == Phase.PREP || g.phase == Phase.REST)) {
                if (!s.stocked(false)) {
                    s.news = "진열대에 빵을 등록하세요";
                    return;
                }
                s.ready = !s.ready;
            }
            return;
        }
        if (s.ready || k < 9) return;
        int index = k - 9;
        switch (v.tab) {
            case SHOP -> {
                if (!g.canEdit() || index == DOOR) return;
                if (v.erase) {
                    s.remove(index);
                    v.erase = false;
                } else if (s.racks.containsKey(index)) {
                    v.brush = Build.SHELF;
                    v.rack = index;
                    v.slot = 0;
                    v.tab = Tab.RACK;
                } else if (!s.floor.containsKey(index)) s.build(index, v.brush);
            }
            case BUILD -> {
                if (index < CATALOG.size() || k == 22) {
                    v.erase = k == 22;
                    if (!v.erase) v.brush = CATALOG.get(index);
                    v.tab = Tab.SHOP;
                }
            }
            case RACK -> {
                if (!g.canEdit()) return;
                if (k >= 27 && k < 27 + s.slots) {
                    v.slot = k - 27;
                    return;
                }
                if (k == 35 && right) {
                    if (!v.confirmWaste) {
                        v.confirmWaste = true;
                        return;
                    }
                    v.confirmWaste = false;
                    Tray t = Objects.requireNonNull(s.racks.get(v.rack)).trays.get(v.slot);
                    s.waste += t.stock;
                    t.stock = 0;
                    t.type = -1;
                    s.news = "판매 칸 비움";
                    return;
                }
                if (index < 12 && s.known[index] && s.register(v.rack, v.slot, index))
                    v.tab = Tab.SHOP;
            }
            case RESEARCH -> {
                if (index < 12 && g.canEdit()) s.study(index);
            }
            case OVEN -> {
                if (g.phase != Phase.PREP && g.phase != Phase.REST) {
                    s.news = "첫 제빵과 정비 중에만 직접 구울 수 있습니다";
                    return;
                }
                if (k == 31) {
                    s.oven = -1;
                    s.news = "제빵 중지";
                    v.tab = Tab.SHOP;
                    return;
                }
                if (index < 12 && s.known[index]) {
                    s.oven = index;
                    v.brush = Build.SHELF;
                    s.news = MENU.get(index).name() + " 굽기 시작";
                    v.tab = Tab.SHOP;
                }
            }
            case OFFICE -> {
                if (k == 27 || k == 28 || k == 29) {
                    int amount = k == 27 ? 10000 : k == 28 ? 100000 : 300000;
                    s.loan(right ? -amount : amount);
                }
                if (!g.canEdit()) return;
                if (k >= 9 && k <= 12) s.upgrade(k - 9);
                if ((k == 18 || k == 19) && right) s.upgrade(k - 14);
            }
            default -> {}
        }
    }
}
