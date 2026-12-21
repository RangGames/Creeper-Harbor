package wiki.creeper.harbor.mahjong;

import static wiki.creeper.harbor.mahjong.BakeryGame.*;
import static wiki.creeper.harbor.mahjong.BoutiqueControls.*;
import static wiki.creeper.harbor.mahjong.BoutiquePanel.*;

import java.util.*;

/** Screen-specific actions share the floor's numbered commands. Zero is display-only. */
final class BoutiqueMenus {
    private static String money(long value) {
        return String.format(Locale.ROOT, "%,d원", value);
    }

    private static final List<String> SCALES =
            List.of("항구 설정", "1", "2", "3", "4", "5", "6", "7", "8", "자동 추정");

    static BoutiquePanel build(View v, Map<Integer, BakeryGame> games) {
        BakeryGame g = games.get(v.room);
        if (v.tab == Tab.HELP) return help();
        if (v.tab == Tab.SETTINGS) return settings(v);
        if (v.tab == Tab.ROOMS) return rooms(v, games);
        if (g == null) {
            var p = new BoutiquePanel(false, 18, 91, true);
            p.add(68, 8, 170, 3, PLAIN, -1, 22, "", "");
            p.add(68, 12, 170, 3, PLAIN, -1, 54, "", "");
            p.add(90, 16, 63, 2, PLAIN, -1, 89, "", "");
            p.add(153, 16, 63, 2, PLAIN, -1, 91, "", "");
            return p;
        }
        Shop s = Objects.requireNonNull(g.shops.get(v.owner));
        if (v.tab == Tab.EXIT) {
            var p = new BoutiquePanel(false, 14, 55, false);
            p.title(2, "이번 판에서 나갈까요?");
            p.title(4, "나가면 내 매장과 이번 판 기록이 사라집니다");
            p.row(7, 3, 0, 2, ACCENT, 55, "돌아가기");
            p.row(7, 3, 1, 2, DANGER, 53, "판 나가기");
            return p;
        }
        if (g.phase == Phase.WAIT) return waiting(v, g);
        if (g.phase == Phase.SITE || (v.tab == Tab.PLOTS && g.phase == Phase.FIT))
            return sites(g, s, v);
        if (v.tab == Tab.REPORT) return report(v, s);
        if (v.tab == Tab.RANK || s.out || g.phase == Phase.END) return rank(v, g);
        return switch (v.tab) {
            case FIRST -> first(v, s);
            case BUILD -> furniture(v, g, s);
            case RACK, OVEN, RESEARCH -> breads(v, g, s);
            case OFFICE -> office(v, g, s);
            default -> manage(g, s);
        };
    }

    private static BoutiquePanel help() {
        var p = new BoutiquePanel(false, 18, 55, false);
        p.title(0, "플레이 방법    ·    마지막 날 보유 금액으로 순위를 정해요");
        p.title(2, "1    부지를 고르고 확정하세요. 90초 후에는 자동 배정돼요");
        p.title(4, "2    매장 바닥을 클릭하세요. 진열대 2개는 무료예요");
        p.title(6, "3    설치한 진열대를 하나씩 클릭해 판매할 빵을 등록하세요");
        p.title(8, "4    첫 제빵을 누르거나 오븐에서 재고를 채우세요");
        p.title(10, "5    영업 중에는 손님이 자동으로 빵을 사 갑니다");
        p.title(12, "정비 때 빵을 다시 굽고 준비를 누르면 다음 영업을 시작해요");
        p.row(14, 3, 0, 1, ACCENT, 55, "돌아가기");
        return p;
    }

    private static BoutiquePanel settings(View v) {
        var p = new BoutiquePanel(false, 18, 55, false);
        p.title(1, "환경 설정");
        p.row(3, 3, 0, 2, BUTTON, 95, "매장 크기   " + (v.wide ? "150%" : "100%"));
        p.row(
                3,
                3,
                1,
                2,
                v.tutorial ? ACCENT : BUTTON,
                96,
                "튜토리얼   " + (v.tutorial ? "ON" : "OFF"));
        p.title(7, "클릭이 어긋나면 게임의 GUI 크기와 맞춰 주세요");
        for (int i = 0; i < 10; i++)
            p.row(
                    9 + i / 5 * 3,
                    3,
                    i % 5,
                    5,
                    v.scale == i ? ACCENT : BUTTON,
                    i == 9 ? 94 : 80 + i,
                    SCALES.get(i));
        p.row(15, 3, 0, 1, PLAIN, 55, "돌아가기");
        return p;
    }

    private static void pages(BoutiquePanel p, View v, int count, int back) {
        p.row(15, 3, 0, 3, PLAIN, v.page > 0 ? 56 : 0, v.page > 0 ? "< 이전" : "");
        p.row(15, 3, 1, 3, PLAIN, back, "돌아가기");
        p.row(15, 3, 2, 3, PLAIN, v.page + 1 < count ? 57 : 0, v.page + 1 < count ? "다음 >" : "");
    }

    private static BoutiquePanel rooms(View v, Map<Integer, BakeryGame> games) {
        var p = new BoutiquePanel(false, 18, 55, false);
        v.invites.clear();
        var open =
                games.entrySet().stream()
                        .filter(
                                e ->
                                        e.getValue().phase == Phase.WAIT
                                                && e.getValue().shops.size() < 12)
                        .toList();
        v.page = Math.min(v.page, Math.max(0, (open.size() - 1) / 4));
        p.row(0, 3, 0, 2, PLAIN, 0, "방 찾기");
        p.row(0, 3, 1, 2, PLAIN, 90, "새로고침");
        if (open.isEmpty()) {
            p.title(6, "지금은 모집 중인 방이 없습니다");
            p.row(9, 3, 0, 1, ACCENT, 22, "새 방 만들기");
        }
        for (int i = 0; i < 4 && v.page * 4 + i < open.size(); i++) {
            var entry = open.get(v.page * 4 + i);
            var room = entry.getValue();
            v.invites.put(27 + i, entry.getKey());
            p.row(
                    3 + i * 3,
                    3,
                    0,
                    1,
                    BUTTON,
                    27 + i,
                    "@#"
                            + entry.getKey()
                            + "   "
                            + room.shops.values().iterator().next().name
                            + "    "
                            + room.shops.size()
                            + "/12명    "
                            + room.last
                            + "일");
        }
        pages(p, v, (open.size() + 3) / 4, 55);
        return p;
    }

    private static BoutiquePanel waiting(View v, BakeryGame g) {
        var p = new BoutiquePanel(false, 18, 91, false);
        boolean host = g.shops.keySet().iterator().next().equals(v.owner);
        p.add(
                0,
                0,
                p.width,
                3,
                PLAIN,
                -1,
                90,
                "모집 중   #" + v.room + "      " + g.shops.size() + " / 12명    ·    새로고침",
                String.join("\n", g.shops.values().stream().map(shop -> shop.name).toList())
                        + "\n이름 변경 · /부띠끄 이름 가게명");
        p.title(3, "마지막 날 보유 금액이 가장 많으면 우승!");
        p.title(5, host ? "혼자 시작하거나 친구를 기다리세요" : "방장이 영업을 시작할 때까지 기다려 주세요");
        for (int i = 0; i < 5; i++) {
            int days = 12 + i * 6;
            p.row(7, 3, i, 5, days == g.last ? ACCENT : BUTTON, host ? 29 + i : 0, days + "일");
        }
        p.row(11, 3, 0, 1, host ? ACCENT : MUTED, host ? 22 : 0, host ? "영업 시작" : "방장 대기 중");
        p.row(15, 3, 0, 4, PLAIN, 58, "플레이 방법");
        p.row(15, 3, 1, 4, PLAIN, 89, "환경 설정");
        p.row(15, 3, 2, 4, PLAIN, 91, "화면 닫기");
        p.row(15, 3, 3, 4, PLAIN, 53, "방 나가기");
        return p;
    }

    static String district(int site) {
        return site < 4 ? "등대 부두" : site < 8 ? "중앙 시장" : "꽃길 공원";
    }

    private static BoutiquePanel sites(BakeryGame g, Shop s, View v) {
        var p = new BoutiquePanel(v.wide, v.wide ? 25 : 18, 91, false);
        int rowHeight = v.wide ? 6 : 4;
        int top = v.wide ? 6 : 4;
        if (g.phase == Phase.FIT) p.row(0, 2, 0, 3, BUTTON, 92, "매장으로");
        else p.row(0, 2, 0, 3, PLAIN, 53, "판 나가기");
        p.row(0, 2, 1, 3, PLAIN, 0, "매장 부지 선택");
        boolean confirmed = g.phase == Phase.SITE && s.site >= 0;
        int selected = confirmed ? s.site : v.plot;
        boolean taken =
                g.shops.values().stream()
                        .anyMatch(o -> o != s && o.site >= 0 && o.site == selected);
        for (int i = 0; i < 12; i++) {
            int site = i;
            var occupant = g.shops.values().stream().filter(o -> o.site == site).findFirst();
            int center = Math.round((152 + 404 * (i / 4) + 168 * (i % 2)) * p.width / 1280f);
            int half = p.width * 79 / 1280;
            String name = occupant.map(o -> o.name).orElse("");
            String title =
                    i == s.site
                            ? "내 매장"
                            : occupant.isPresent()
                                    ? BoutiquePanel.fit(name, 2 * half)
                                    : (i + 1) + "번";
            p.add(
                    center - half,
                    top + (i % 4 / 2) * rowHeight,
                    half * 2,
                    rowHeight,
                    i == selected && !taken ? ACCENT : occupant.isPresent() ? MUTED : BUTTON,
                    PLOT,
                    confirmed || occupant.isPresent() ? 0 : 18 + i,
                    title,
                    name);
        }
        int footer = p.lines - 4;
        String hint =
                selected < 0 || taken
                        ? "선점된 부지입니다. 다시 선택하세요"
                        : district(selected)
                                + " "
                                + (selected + 1)
                                + "번   ·   "
                                + (selected < 4 ? "선원과 직장인" : selected < 8 ? "다양한 손님" : "어린이와 가족");
        p.add(0, footer, p.width / 2, 2, PLAIN, -1, 0, hint, "");
        p.add(
                0,
                footer + 2,
                p.width / 2,
                2,
                PLAIN,
                -1,
                0,
                confirmed
                        ? "다른 매장을 기다리고 있어요"
                        : selected < 0 || taken
                                ? "시간 종료 시 자동 배정"
                                : "추천 메뉴   "
                                        + (selected < 4 ? "바게트" : selected < 8 ? "식빵 · 도넛" : "꽈배기"),
                "");
        if (confirmed) p.add(p.width / 2, footer, p.width / 2, 4, ACCENT, -1, 0, "부지 확정", "");
        else {
            p.row(
                    footer,
                    4,
                    2,
                    4,
                    g.shops.size() == 12 && g.phase == Phase.FIT ? MUTED : BUTTON,
                    g.shops.size() == 12 && g.phase == Phase.FIT ? 0 : 30,
                    "자동 배정");
            p.row(
                    footer,
                    4,
                    3,
                    4,
                    taken || selected < 0 ? MUTED : ACCENT,
                    taken || selected < 0 ? 0 : 31,
                    "이곳에 열기");
        }
        return p;
    }

    private static BoutiquePanel first(View v, Shop s) {
        var p = new BoutiquePanel(v.wide, 7, 92, false);
        int id = s.firstBread();
        if (id < 0) {
            p.row(1, 4, 0, 1, ACCENT, 92, "매장으로");
            return p;
        }
        int amount = 4 * s.inspection * MENU.get(id).yieldCount();
        p.row(
                0,
                3,
                0,
                1,
                PLAIN,
                0,
                "첫 제빵    "
                        + MENU.get(id).name()
                        + " "
                        + amount
                        + "개    ·    재료비 "
                        + money((long) s.price(id) * s.inspection));
        p.row(3, 3, 0, 3, PLAIN, 92, "매장으로");
        p.row(3, 3, 1, 3, BUTTON, 47, "오븐 열기");
        boolean enough = s.money >= (long) s.price(id) * s.inspection;
        p.row(3, 3, 2, 3, enough ? ACCENT : MUTED, enough ? 32 : 0, enough ? "굽고 문 열기" : "자금 부족");
        return p;
    }

    private static BoutiquePanel manage(BakeryGame g, Shop s) {
        var p = new BoutiquePanel(false, 18, 92, false);
        p.title(0, district(s.site) + " " + (s.site + 1) + "번점    ·    " + g.headline());
        p.title(2, "보유 " + money(s.money) + "    판매 " + s.sold + "개    부채 " + money(s.debt));
        p.title(4, s.news);
        String[] items = {"가구점", "오븐", "레시피 연구", "직원과 확장", "일별 결산", "순위"};
        for (int i = 0; i < 6; i++) p.row(6 + i / 3 * 3, 3, i % 3, 3, BUTTON, 46 + i, items[i]);
        p.row(12, 3, 0, 4, PLAIN, 58, "플레이 방법");
        p.row(12, 3, 1, 4, PLAIN, 89, "환경 설정");
        p.add(153, 12, 76, 3, PLAIN, -1, 91, "화면만 닫기", "시간은 계속 흐릅니다. /부띠끄로 복귀하세요");
        p.row(12, 3, 3, 4, PLAIN, 53, "판 나가기");
        p.row(15, 3, 0, 1, ACCENT, 92, "매장으로");
        return p;
    }

    private static BoutiquePanel furniture(View v, BakeryGame g, Shop s) {
        boolean edit = g.canEdit() && !s.ready;
        var p = new BoutiquePanel(v.wide, 11, 92, false);
        int w = p.width;
        p.add(
                0,
                0,
                w - 92,
                3,
                PLAIN,
                -1,
                0,
                edit ? "가구점    ·    선택 후 바닥을 클릭하세요" : "가구점    ·    정비 때 배치할 수 있어요",
                "");
        p.add(
                w - 92,
                0,
                54,
                3,
                PLAIN,
                -1,
                edit ? 22 : 0,
                edit ? "철거 도구" : "",
                "진열대와 벽은 회수됩니다. 장식은 환불되지 않습니다");
        p.add(w - 38, 0, 38, 3, PLAIN, -1, 92, "닫기", "");
        for (Build b : CATALOG) {
            int i = CATALOG.indexOf(b), x = w * i / 9;
            int n = b == Build.SHELF ? s.freeRacks : s.freeWalls;
            String cost =
                    s.cost(b) == 0
                            ? "무료 " + n + "개"
                            : s.cost(b) < 10000 ? money(s.cost(b)) : s.cost(b) / 10000 + "만원";
            p.add(
                    x,
                    3,
                    w * (i + 1) / 9 - x,
                    8,
                    !edit || s.money < s.cost(b)
                            ? MUTED
                            : !v.erase && v.brush == b ? ACCENT : BUTTON,
                    4 + i,
                    edit ? 9 + i : 0,
                    (i == 8 ? "가판대" : b.title) + "\n" + cost,
                    b.title
                            + " · "
                            + cost
                            + "\n"
                            + (i == 0
                                    ? "배치 후 진열대를 클릭해 빵을 등록하세요"
                                    : i == 1
                                            ? "손님 동선을 바꿉니다"
                                            : "디자인 +" + b.score() + " · 근처 손님의 구매 확률 증가"));
        }
        return p;
    }

    private static BoutiquePanel breads(View v, BakeryGame g, Shop s) {
        boolean simple =
                v.tab == Tab.RACK
                        && s.slots == 1
                        && java.util.stream.IntStream.range(4, 12).noneMatch(i -> s.known[i]);
        var p = new BoutiquePanel(v.wide, simple ? 11 : 18, 92, false);
        boolean study = v.tab == Tab.RESEARCH, oven = v.tab == Tab.OVEN;
        boolean edit = g.canEdit() && !s.ready && (!oven || g.phase != Phase.FIT);
        String title = study ? "레시피 연구" : oven ? "오븐" : "진열대";
        String hint =
                oven && g.phase == Phase.FIT
                        ? "진열대 등록 후 첫 제빵에서 열립니다"
                        : !edit
                                ? "정비 중 변경 가능"
                                : study
                                        ? "보유 " + money(s.money)
                                        : oven ? "등록한 빵을 선택해 계속 굽기" : "판매할 빵을 선택하세요";
        p.add(
                0,
                0,
                p.width - 42,
                3,
                PLAIN,
                -1,
                0,
                !study && !oven && s.news.contains("먼저 판매") ? s.news : title + "   ·   " + hint,
                "");
        p.add(p.width - 42, 0, 42, 3, PLAIN, -1, 92, "닫기", "");
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < MENU.size(); i++) if (study || s.known[i]) order.add(i);
        if (oven) order.sort(Comparator.comparing(id -> !registered(s, id)));
        if (study) order.sort(Comparator.comparing(id -> s.known[id]));
        int cols = order.size() <= 4 ? 4 : 6;
        int cardRows = simple ? 6 : order.size() <= cols ? 9 : 5;
        for (int j = 0; j < order.size(); j++) {
            int i = order.get(j);
            Bread b = MENU.get(i);
            boolean enabled = edit && (study ? !s.known[i] : !oven || registered(s, i));
            String note =
                    study
                            ? (s.known[i] ? "연구 완료" : b.research() / 10000 + "만원")
                            : oven
                                    ? (registered(s, i) ? s.oven == i ? "굽는 중" : "굽기" : "미등록")
                                    : money(s.price(i));
            String tip =
                    b.name()
                            + " · 판매가 "
                            + money(s.price(i))
                            + "\n선호 손님 · "
                            + b.preference()
                            + "\n숙련 "
                            + s.xp[i]
                            + "회 · 100/250회 승급\n한 번에 최대 "
                            + 4 * s.inspection * b.yieldCount()
                            + "개 · 기본 재료비 "
                            + money((long) s.price(i) * s.inspection);
            if (i == 6 || i == 7) tip += "\n딸기와 초코 중 한 종류만 연구";
            if (i == 9 || i == 10) tip += "\n크로와상과 고로케 중 한 종류만 연구";
            boolean pick = v.tutorial && !study && !oven && s.recommends(i);
            if (pick) note = "상권 추천";
            int x = (j % cols) * p.width / cols;
            p.add(
                    x,
                    3 + cardRows * (j / cols),
                    ((j % cols) + 1) * p.width / cols - x,
                    cardRows,
                    !enabled ? MUTED : pick || (oven && s.oven == i) ? ACCENT : BUTTON,
                    i == 1 || i == 6 ? 14 : i == 7 ? 15 : 13,
                    enabled ? 9 + i : 0,
                    b.name() + "\n" + note,
                    tip);
        }
        if (!study && !oven) {
            Rack r = Objects.requireNonNull(s.racks.get(v.rack));
            if (simple) {
                Tray t = r.trays.getFirst();
                if (t.type >= 0)
                    p.row(
                            9,
                            2,
                            0,
                            1,
                            PLAIN,
                            edit ? 135 : 0,
                            v.confirmWaste
                                    ? "다시 누르면 재고가 사라집니다"
                                    : MENU.get(t.type).name()
                                            + " "
                                            + t.stock
                                            + "개"
                                            + (edit ? "   ·   비우기" : ""));
                return p;
            }
            for (int i = 0; i < s.slots; i++) {
                Tray t = r.trays.get(i);
                p.row(
                        13,
                        3,
                        i,
                        s.slots,
                        i == v.slot ? ACCENT : BUTTON,
                        edit ? 27 + i : 0,
                        (i + 1)
                                + "번 "
                                + (t.type < 0 ? "빈 칸" : MENU.get(t.type).name() + " " + t.stock));
            }
            if (edit)
                p.row(16, 2, 0, 1, PLAIN, 135, v.confirmWaste ? "다시 누르면 재고가 사라집니다" : "선택한 칸 비우기");
        } else if (oven) {
            if (edit) p.row(13, 3, 0, 2, BUTTON, 31, "굽기 중지");
            p.row(13, 3, 1, 2, ACCENT, 92, "매장으로");
            p.title(17, s.oven < 0 ? "미등록 빵은 매장의 진열대를 먼저 클릭해 등록하세요" : "가득 차면 자동으로 멈춥니다");
        } else p.title(15, s.news);
        return p;
    }

    private static boolean registered(Shop s, int id) {
        return s.racks.values().stream()
                .anyMatch(r -> r.trays.stream().anyMatch(t -> t.type == id));
    }

    private static BoutiquePanel office(View v, BakeryGame g, Shop s) {
        var p = new BoutiquePanel(v.wide, 16, 92, false);
        boolean edit = g.canEdit() && !s.ready;
        String[] tabs = {"직원", "확장", "대출", "닫기"};
        for (int i = 0; i < 4; i++)
            p.row(0, 3, i, 4, i == v.office ? ACCENT : BUTTON, i == 3 ? 92 : 60 + i, tabs[i]);
        p.title(
                4,
                v.office == 2
                        ? "남은 대출 " + money(s.debt) + "   ·   개점마다 이자 27.9%"
                        : edit ? "보유 금액 " + money(s.money) : "정비 중에만 변경할 수 있습니다");
        if (v.office == 2) {
            for (int i = 0; i < 3; i++) {
                String amount = List.of("1만원", "10만원", "30만원").get(i);
                p.row(6, 3, i, 3, BUTTON, s.ready ? 0 : 27 + i, amount + " 대출");
                p.row(9, 3, i, 3, ACCENT, s.ready ? 0 : 127 + i, amount + " 상환");
            }
            p.title(12, "하루 30만원 한도   ·   대출 잔액 150만원 이상 부도");
        } else {
            for (int i = 0; i < 2; i++) {
                boolean hired = i == 0 ? s.chef : s.tout;
                String role = i == 0 ? "요리사" : "호객 직원";
                String label =
                        v.office == 0
                                ? role + (hired ? " 해고" : " 고용") + "\n" + (hired ? "근무 중" : "70만원")
                                : i == 0
                                        ? "진열 칸 " + s.slots + "/4\n한 칸 추가 100만원"
                                        : "용량 " + s.capacity + "/500\n100개 추가 50만원";
                int code = v.office == 0 ? (hired ? 118 + i : 11 + i) : 9 + i;
                p.add(
                        i * p.width / 2,
                        6,
                        p.width / 2,
                        7,
                        !edit ? MUTED : v.office == 0 && hired ? DANGER : BUTTON,
                        v.office == 0 ? i + 1 : i + 4,
                        edit ? code : 0,
                        label,
                        v.office != 0 ? "" : i == 0 ? "영업 중 자동 제빵 · 매출 20%" : "방문 확률 증가 · 매출 10%");
            }
        }
        p.title(
                14,
                v.office == 0 && v.tutorial && !s.chef && !s.tout && !s.news.contains("부족")
                        ? "요리사   자동 제빵 · 매출 20%      호객 직원   방문 증가 · 매출 10%"
                        : s.news);
        return p;
    }

    private static BoutiquePanel rank(View v, BakeryGame g) {
        var p = new BoutiquePanel(v.wide, 18, 55, false);
        var all = g.ranking();
        // Three lines center player names rendered by the native Unicode font.
        int perPage = 4;
        v.page = Math.min(v.page, (all.size() - 1) / perPage);
        p.row(0, 3, 0, 3, ACCENT, 90, "순위 갱신");
        p.row(0, 3, 1, 3, PLAIN, 50, "일별 결산");
        p.row(0, 3, 2, 3, PLAIN, 53, "판 나가기");
        for (int i = 0; i < perPage && v.page * perPage + i < all.size(); i++) {
            int j = v.page * perPage + i;
            Shop s = all.get(j);
            p.add(
                    0,
                    3 + i * 3,
                    p.width,
                    3,
                    s == g.shops.get(v.owner) ? ACCENT : PAPER,
                    -1,
                    0,
                    "@"
                            + (s.out ? "탈락" : (j + 1) + "위")
                            + "     "
                            + s.name
                            + "     "
                            + money(s.money),
                    "부채 " + money(s.debt) + " · 디자인 " + s.design() + "점");
        }
        pages(p, v, (all.size() + perPage - 1) / perPage, 55);
        return p;
    }

    private static BoutiquePanel report(View v, Shop s) {
        var p = new BoutiquePanel(v.wide, 18, 55, false);
        p.row(0, 3, 0, 3, ACCENT, 0, "일별 결산");
        p.row(0, 3, 1, 3, PLAIN, 51, "순위");
        p.row(0, 3, 2, 3, PLAIN, 53, "판 나가기");
        var list = s.reports;
        if (list.isEmpty()) p.title(8, "첫 영업을 마치면 결산표가 열립니다");
        else {
            v.page = Math.min(v.page, list.size() - 1);
            var r = list.get(list.size() - 1 - v.page);
            p.row(3, 2, 0, 1, PAPER, 0, r.day() + "일차   ·   " + r.grade());
            p.row(
                    5,
                    2,
                    0,
                    1,
                    PAPER,
                    0,
                    "방문 " + r.guests() + "명     구매 " + r.buyers() + "명     판매 " + r.sold() + "개");
            p.row(7, 2, 0, 1, PAPER, 0, "매출     " + money(r.sales()));
            p.row(9, 2, 0, 1, PAPER, 0, "제빵과 구입     " + money(r.costs()));
            p.row(11, 2, 0, 1, PAPER, 0, "급여와 폐기 및 세금     " + money(r.fees()));
            p.row(13, 2, 0, 1, r.net() < 0 ? DANGER : ACCENT, 0, "순이익     " + money(r.net()));
        }
        pages(p, v, list.size(), 55);
        return p;
    }
}
