package wiki.creeper.harbor.core.gui;

import static wiki.creeper.harbor.core.gui.PanelCanvas.*;

import java.util.Set;
import org.bukkit.Material;

/** The inventory frame is shared. Only buttons owned by the menu may be covered. */
final class CatalogPanels {
    private CatalogPanels() {}

    static final Set<String> KEYS =
            Set.of(
                    "HousingMenu#appearance",
                    "DayBook#open",
                    "Notebook#menu",
                    "DockDirectory#showBrowse",
                    "DockDirectory$Browser#<init>",
                    "DockPeople#visitorsMenu",
                    "DecorShop#openShop",
                    "SailingMap#open",
                    "CollectionMenu#open",
                    "AquariumMenu#open",
                    "MailMenu#show",
                    "LetterMenu#show",
                    "AuctionMenu#showHistory",
                    "ShopManager#open",
                    "LobbyStores#open",
                    "MealOrders#open",
                    "KitchenShelf#notebook",
                    "FishUses#ingredientMenu",
                    "GiftMenu#open",
                    "ProfileMenu#show",
                    "TalkListMenu#show",
                    "TalkListMenu#prefsMenu",
                    "TalkListMenu#showOpen",
                    "TalkListMenu#showPicker",
                    "TalkOpenMenu#show",
                    "TalkOpenMenu#members",
                    "TalkOpenMenu#member",
                    "TalkOpenMenu#bans",
                    "TalkOpenMenu#pickFriend",
                    "MacroGuard#challenge",
                    "ShopMenus#openShop",
                    "ShopMenus#openTitles",
                    "ChestMenu#showChest",
                    "DyeMenu#open",
                    "PassMenu#open",
                    "FortuneMenu#shuffle",
                    "FortuneMenu#pick",
                    "FortuneMenu#finished",
                    "FortuneMenu#pickRoom",
                    "FortuneMenu#pickFriend",
                    "PianoListener#choose",
                    "EditorPickers#show",
                    "ObjectiveEditor#chooseType",
                    "EventCalendarMenu#open",
                    "DockTool#choose");

    static boolean supports(String key) {
        return KEYS.contains(key);
    }

    private static void labels(PanelCanvas c, int[] slots, String... names) {
        for (int i = 0; i < slots.length; i++)
            c.btn(slots[i], 34, c.selected(slots[i]) ? "a" : "card", names[i]);
    }

    // Center a caption only when no adjacent item can be displaced.
    private static void action(PanelCanvas c, int s, int w, String style, String label) {
        if (!c.has(s)) return;
        int room = Math.min(s % 9, 8 - s % 9);
        for (int j = 1; j <= room; j++)
            if (c.has(s - j) || c.has(s + j)) {
                room = j - 1;
                break;
            }
        if (room == 0 && w > 34) w = 34;
        if (s % 9 == 0 || s % 9 == 8 || c.has(s - 1) || c.has(s + 1)) {
            c.cell(s);
            return;
        }
        if (w > 34 && (room < 2 || c.has(s - 2) || c.has(s + 2))) w = 34;
        c.btn(s, w, style, label);
    }

    private static void line(PanelCanvas c, int s, String style, String label) {
        if (!c.has(s)) return;
        int start = s / 9 * 9;
        if (c.count(start, start + 8) != 1) return;
        c.tile(style, 8, y(s) - 8, 160, 16);
        boolean left = s == start;
        c.text(left ? 98 : 88, y(s), left ? 134 : 151, label, style.equals("card") ? INK : PAPER);
        if (left) {
            c.keep(s);
            var m = c.menu;
            if (m != null) m.extendRow(s);
        } else c.cover(s, 8, y(s) - 8, 160, 16);
    }

    private static void rows(PanelCanvas c, int start, int end) {
        for (int i = start; i < end; i++) if (c.has(i)) line(c, i, "card", c.name(i));
    }

    private static void back(PanelCanvas c) {
        c.btn(c.bottom + 4, 70, "a", "돌아가기");
    }

    private static void list(PanelCanvas c, int start, int end) {
        rows(c, start, end);
        c.arrows();
    }

    private static void cards(PanelCanvas c, int start, int end) {
        for (int s = start; s < end; s++)
            if (c.has(s)) action(c, s, 34, c.selected(s) ? "a" : "card", c.name(s));
    }

    static String draw(PanelCanvas c, String key) {
        int b = c.bottom;
        String heading = c.title;
        switch (key) {
            case "CollectionMenu#open" -> {
                heading = c.value(1, "물고기 도감");
                for (int slot = 0; slot <= 7; slot++) if (c.selected(slot)) c.box(slot, "a", 16);
                c.text(26, 9, 36, c.value(2, ""), PAPER);
                c.text(149, 9, 34, c.value(0, ""), PAPER);
                if (c.value(3, "").equals("empty")) line(c, 22, "card", c.name(22));
                else c.grid(9, 44);
                c.arrows();
                String[] names = {"필터", "등급", "정렬", "최근", "초기"};
                for (int i = 0; i < names.length; i++)
                    c.btn(47 + i, 16, c.selected(47 + i) ? "a" : "b", names[i]);
            }
            case "AquariumMenu#open" -> {
                for (int i = 0; i < 16; i++) c.box(MenuGrid.showcase(i), "card", 34);
                if (c.count(9, 44) == 1) line(c, 22, "card", c.name(22));
                c.arrows();
                c.btn(47, 34, "a", "기증함");
                c.btn(49, 34, "b", c.name(49));
                c.btn(51, 34, "b", "필터");
            }
            case "HousingMenu#appearance" -> {
                line(c, 4, "d", c.name(4));
                labels(
                        c,
                        new int[] {11, 13, 15, 20, 22, 24},
                        "이름",
                        "인사말",
                        "입장 위치",
                        "시간",
                        "날씨",
                        "경계");
                back(c);
            }
            case "DayBook#open" -> {
                boolean lobby = c.value(90, "play").equals("lobby");
                heading = lobby ? "오늘의 항구수첩 · 로비" : "오늘의 항구수첩";
                if (c.has(0)) {
                    boolean journey = !lobby && c.type(8) == Material.COMPASS;
                    c.tile("d", 8, 23, journey ? 104 : 160, 16);
                    if (journey) c.tile("a", 116, 23, 34, 16);
                    c.text(62, 31, 72, "이슬의 주간 특별전", PAPER);
                    c.text(journey ? 133 : 150, 31, journey ? 30 : 34, "살펴보기", PAPER);
                    c.keep(0);
                    var menu = c.menu;
                    if (menu != null) menu.extendRow(0);
                }
                String[] entries = {
                    "추천 의뢰",
                    lobby ? "도감 정리" : c.type(13) == Material.FISHING_ROD ? "추천 어종" : "오늘의 일감",
                    lobby ? "친구 목록" : "동행 구하기",
                    "해역 준비물",
                    "우편함",
                    lobby ? "경매장" : "보스 수첩",
                    "물고기 용도",
                    "이웃 부두",
                    "여관 요리",
                    "낚시 대회",
                    "전투 보상",
                    "재료 주문"
                };
                for (int i = 0; i < entries.length; i++) {
                    int center = 10 + 3 * i;
                    if (!c.has(center)) continue;
                    c.btn(center, 52, center == 22 ? "a" : "card", entries[i]);
                    c.hide(center - 1);
                    c.hide(center + 1);
                }
            }
            case "DockTool#choose" -> {
                c.band(0, "부두 건축 도구   ·   " + c.value(1, "1단계"));
                String[] speed = {"정밀", "빠르게", "즉시"}, time = {"0.4초", "0.2초", "한 번에 파괴"};
                for (int i = 0; i < 3; i++) {
                    int s = 10 + i * 3, xx = x(s);
                    if (!c.has(s)) continue;
                    boolean on = c.selected(s);
                    c.tile("card", xx - 25, 40, 50, 35);
                    c.text(xx, 49, 46, (i + 1) + "단계 " + speed[i], INK);
                    c.tile(on ? "a" : "b", xx - 25, 59, 50, 16);
                    c.text(xx, 66, 46, time[i], PAPER);
                    c.cover(s, xx - 25, 40, 50, 35);
                }
                back(c);
            }
            case "Notebook#menu" -> {
                if (c.value(98, "title").equals("book")) {
                    heading = "무인도 도감";
                    for (int i = 0; i < 8; i++) c.box(10 + 2 * (i % 4) + 18 * (i / 4), "card", 34);
                    c.btn(37, 32, "b", "뒤로");
                    c.btn(40, 52, "a", "발견 기록");
                } else {
                    heading = "떠오른 무인도";
                    c.band(0, c.value(96, "섬 탐색 중"));
                    for (int s = 9; s <= 17; s++)
                        if (c.has(s)) c.box(s, c.selected(s) ? "a" : "card", 34);
                    line(c, 22, "card", "탐험 안내   ·   채집과 낚시");
                    c.btn(37, 16, "a", "항로");
                    c.btn(38, 16, "b", "도감");
                    c.btn(40, 34, "b", "제작");
                    c.btn(42, 16, "b", "공유");
                    c.btn(43, 16, "b", "갱신");
                }
            }
            case "MailMenu#show", "LetterMenu#show" -> {
                boolean gifts = key.startsWith("Mail");
                boolean archive = c.value(98, "").equals("archive");
                c.btn(1, 52, gifts ? "a" : "b", "선물");
                c.btn(4, 52, !gifts && !archive ? "a" : "b", "편지");
                c.btn(7, 52, archive ? "a" : "b", "보관함");
                if (c.count(9, 44) == 1 && c.value(97, "").equals("empty"))
                    line(c, 22, "card", c.name(22));
                c.arrows();
                c.btn(
                        49,
                        52,
                        "a",
                        gifts ? (c.type(49) == Material.CLOCK ? "새로고침" : "모두 받기") : "모두 읽기");
            }
            case "AuctionMenu#showHistory" -> {
                c.btn(3, 34, c.selected(3) ? "a" : "b", "판매");
                c.btn(5, 34, c.selected(5) ? "a" : "b", "구매");
                list(c, 9, b);
                c.btn(49, 52, "a", "목록");
            }
            case "DockDirectory#showBrowse",
                    "DockDirectory$Browser#<init>",
                    "DockPeople#visitorsMenu" -> {
                list(c, 9, b);
                if (key.startsWith("DockDirectory")) {
                    for (int slot = 0; slot < 9; slot++) if (c.selected(slot)) c.box(slot, "a", 16);
                    c.btn(47, 34, "b", "뒤로");
                    c.btn(49, 34, "a", c.name(49));
                } else back(c);
            }
            case "TalkListMenu#show" -> list(c, 0, 36);
            case "TalkListMenu#showOpen", "TalkOpenMenu#members" -> list(c, 0, b);
            case "TalkListMenu#showPicker",
                    "TalkOpenMenu#bans",
                    "TalkOpenMenu#pickFriend",
                    "FortuneMenu#pickRoom",
                    "FortuneMenu#pickFriend" -> {
                list(c, 0, b);
                action(c, b + 4, 52, "a", c.name(b + 4));
            }
            case "SailingMap#open" -> {
                for (int i = 0; i < b; i++) if (c.has(i)) action(c, i, 34, "card", c.name(i));
            }
            case "MealOrders#open" -> c.grid(0, c.size - 1);
            case "GiftMenu#open" -> {
                line(c, 4, "d", c.name(4));
                c.grid(9, c.size - 1);
            }
            case "KitchenShelf#notebook" -> {
                line(c, 4, "d", c.name(4));
                cards(c, 9, 18);
                back(c);
            }
            case "FishUses#ingredientMenu" -> line(c, 13, "card", c.name(13));
            case "ProfileMenu#show" -> {
                line(c, 4, "d", c.name(4));
                cards(c, 9, b);
                for (int s = b; s < c.size; s++) if (c.has(s)) action(c, s, 34, "b", c.name(s));
            }
            case "TalkListMenu#prefsMenu" -> {
                c.band(0, "채팅 목록에 표시할 정보");
                for (int i = 9; i <= 16; i++)
                    if (c.has(i)) c.box(i, c.type(i) == Material.LIME_DYE ? "a" : "sm", 16);
                c.box(18, "b", 16);
                c.box(26, "a", 16);
            }
            case "TalkOpenMenu#show" -> {
                line(c, 4, "d", c.name(4));
                line(c, 31, "card", c.name(31));
                c.btn(49, 52, "a", c.name(49));
                c.arrows();
            }
            case "TalkOpenMenu#member", "PianoListener#choose" -> {
                cards(c, 0, b);
                cards(c, b, c.size);
            }
            case "DyeMenu#open" -> {
                line(c, 4, "d", c.name(4));
                c.arrows();
                action(c, b + 4, 52, "a", c.name(b + 4));
            }
            case "PassMenu#open" -> {
                if (c.value(0, "").equals("compare")) {
                    c.btn(4, 160, "card", c.name(4));
                    for (int slot : new int[] {9, 27}) {
                        boolean plus = slot == 27;
                        int top = y(slot) - 8;
                        int height = plus ? 52 : 34;
                        for (int offset = 0; offset < height; offset += 18)
                            c.tile(plus ? "d" : "card", 8, top + offset, 160, 16);
                        c.keep(slot);
                        var owner = c.menu;
                        if (owner != null) owner.artwork(slot, 8, top, 160, height, false);
                        c.text(96, y(slot), 136, c.value(slot, ""), plus ? 0xffdb80 : INK);
                        c.text(96, y(slot) + 18, 136, c.value(slot + 9, ""), plus ? PAPER : TEAL);
                    }
                    c.text(96, 121, 135, c.value(46, ""), PAPER);
                    c.keep(0);
                } else if (c.value(0, "").equals("rewards")) {
                    for (int i = 0; i < 3; i++) {
                        int left = 8 + 36 * i;
                        boolean active = c.selected(i * 2);
                        c.tile(active ? "a" : "card", left, 23, 34, 16);
                        c.text(
                                left + 17,
                                31,
                                30,
                                switch (i) {
                                    case 0 -> "일일";
                                    case 1 -> "주간";
                                    default -> "보상";
                                },
                                active ? PAPER : INK);
                        c.cover(i * 2, left, 23, 34, 16);
                    }
                    c.btn(7, 52, "card", c.name(7));
                    for (int slot : new int[] {9, 18, 27}) {
                        c.tile(c.selected(slot) ? "a" : "card", 8, y(slot) - 8, 52, 16);
                        c.text(
                                34,
                                y(slot),
                                48,
                                slot == 9 ? "단계" : c.name(slot),
                                c.selected(slot) ? PAPER : INK);
                        c.cover(slot, 8, y(slot) - 8, 52, 16);
                    }
                    for (int slot = 12; slot <= 17; slot++) {
                        if (!c.has(slot)) continue;
                        c.btn(
                                slot,
                                16,
                                c.selected(slot)
                                        ? "a"
                                        : c.type(slot) == Material.YELLOW_STAINED_GLASS_PANE
                                                ? "b"
                                                : "card",
                                c.value(slot, ""));
                        for (int reward : new int[] {slot + 9, slot + 18}) {
                            c.tile(
                                    c.selected(reward) ? "a" : "card",
                                    x(reward) - 8,
                                    y(reward) - 8,
                                    16,
                                    16);
                            c.keep(reward);
                            if (!c.has(reward)) c.text(x(reward), y(reward), 14, "-", INK);
                        }
                    }
                    c.btn(40, 160, "d", c.name(40));
                    c.btn(47, 52, "card", c.value(47, ""));
                    if (c.has(50)) {
                        c.tile("card", 80, 113, 70, 16);
                        c.text(115, 121, 67, c.value(50, ""), INK);
                        c.cover(50, 80, 113, 70, 16);
                    }
                    c.arrows();
                } else {
                    labels(c, new int[] {2, 4, 6}, "일일", "주간", "보상");
                }
            }
            case "FortuneMenu#pick", "FortuneMenu#finished" -> {
                line(c, 4, "d", c.name(4));
                for (int s = 11; s <= 15; s += 2) c.box(s, "card", 34);
                line(c, 22, "card", c.name(22));
                c.btn(47, 34, "b", "소라톡");
                c.btn(51, 34, "b", "궁합");
            }
            case "EventCalendarMenu#open" -> line(c, 4, "card", "일정을 불러오고 있어요.");
            case "ObjectiveEditor#chooseType" -> c.btn(26, 16, "b", "취소");
            case "FortuneMenu#shuffle", "MacroGuard#challenge" -> {
                /* Live/random positions remain independent. */
            }
            case "ChestMenu#showChest" -> {
                line(c, 4, "d", c.name(4));
                c.arrows();
            }
            case "DecorShop#openShop",
                    "ShopManager#open",
                    "LobbyStores#open",
                    "ShopMenus#openShop",
                    "ShopMenus#openTitles",
                    "EditorPickers#show" -> {
                boolean departments =
                        key.equals("DecorShop#openShop") && c.value(1, "").equals("departments");
                if (departments) {
                    for (int slot : new int[] {0, 2, 4, 6}) {
                        int width = slot == 6 ? 52 : 34;
                        int left = 8 + 18 * slot;
                        c.tile(c.selected(slot) ? "a" : "b", left, 23, width, 16);
                        c.text(left + width / 2, 31, width - 4, c.name(slot), PAPER);
                        c.cover(slot, left, 23, width, 16);
                    }
                }
                if (key.equals("ShopMenus#openShop")) {
                    for (int slot = b + 2; slot <= b + 5; slot++)
                        if (c.value(slot, "").equals("active")) c.box(slot, "a", 16);
                }
                c.grid(departments ? 9 : 0, b - 1);
                c.arrows();
                if (c.count(b + 1, b + 7) == 0 && !c.value(0, "").isBlank())
                    c.bandCenter(b + 4, c.value(0, ""));
            }
            default -> {
                if (!c.value(99, "").isBlank()) {
                    line(c, 13, "d", c.value(100, c.name(13)));
                    if (c.count(27, 44) == 0 && c.count(18, 26) <= 4) {
                        for (int s = 18; s < 27; s++)
                            if (c.has(s)) {
                                int width =
                                        s % 9 >= 2 && s % 9 <= 6 && !c.has(s - 2) && !c.has(s + 2)
                                                ? 50
                                                : 34;
                                int left = x(s) - width / 2;
                                c.tile("card", left, 59, width, 35);
                                c.keep(s);
                                c.text(x(s), 85, width - 6, c.name(s), INK);
                                var menu = c.menu;
                                if (menu != null) menu.artwork(s, left, 59, width, 35, false);
                            }
                    } else cards(c, 18, b);
                    action(c, b + 4, 52, "b", c.name(b + 4));
                }
            }
        }
        return heading;
    }
}
