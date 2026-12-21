package wiki.creeper.harbor.mahjong;

import java.util.*;
import java.util.random.RandomGenerator;

/** Creeper Boutique. One step is 100 ms. All balances are local to this room. */
final class BakeryGame {
    static final int DOOR = 31;

    enum Phase {
        WAIT("모집"),
        SITE("부지 선택"),
        FIT("진열대 배치"),
        PREP("첫 제빵"),
        COUNT("개업 대기"),
        OPEN("영업"),
        REST("정비"),
        END("최종 순위");
        final String title;

        Phase(String title) {
            this.title = title;
        }
    }

    record Bread(
            String name,
            int yieldCount,
            int research,
            int first,
            int second,
            int third,
            String preference) {
        int price(int xp) {
            return xp >= 250 ? third : xp >= 100 ? second : first;
        }
    }

    static final List<Bread> MENU =
            List.of(
                    new Bread("식빵", 3, 0, 1500, 1950, 2530, "전체"),
                    new Bread("도넛", 3, 0, 1500, 1950, 2530, "전체"),
                    new Bread("바게트", 3, 0, 2200, 2860, 3710, "성인"),
                    new Bread("꽈배기", 3, 0, 2200, 2860, 3710, "어린이"),
                    new Bread("팥빵", 3, 250000, 2700, 3510, 4560, "전체"),
                    new Bread("계란빵", 3, 400000, 3500, 4550, 5910, "전체"),
                    new Bread("딸기크림빵", 2, 500000, 5000, 6500, 8450, "여성"),
                    new Bread("초코크림빵", 2, 500000, 5000, 6500, 8450, "남성"),
                    new Bread("샌드위치", 2, 600000, 4500, 5850, 7600, "전체"),
                    new Bread("크로와상", 2, 700000, 6200, 8060, 10470, "여성"),
                    new Bread("고로케", 2, 700000, 6200, 8060, 10470, "남성"),
                    new Bread("쉬폰 케잌", 1, 2200000, 8500, 11050, 14360, "여성"));
    static final List<String> EVENTS =
            List.of(
                    "평일",
                    "빵 축제 · 방문 증가",
                    "위생 검사 · 전량 폐기",
                    "방문 감소",
                    "어린이날",
                    "성인 손님",
                    "직장인 손님",
                    "주부 모임",
                    "도둑 출몰",
                    "지출 4배",
                    "추가 세금",
                    "특가 2배",
                    "마니아 방문",
                    "특별 손님",
                    "투자자 방문",
                    "디자이너 방문");

    enum Build {
        SHELF("진열대", 100000),
        WALL("벽", 2000),
        POT("화분", 30000),
        BOOK("책장", 30000),
        TREE("트리", 40000),
        LAMP("가로등", 30000),
        LOTUS("연꽃", 40000),
        CHAIR("의자", 30000),
        PAPER("신문 가판대", 30000);
        final String title;
        final int cost;

        Build(String title, int cost) {
            this.title = title;
            this.cost = cost;
        }

        int score() {
            return this == SHELF || this == WALL ? 0 : cost / 10000;
        }
    }

    static final class Tray {
        int type = -1;
        int stock;
    }

    static final class Rack {
        final List<Tray> trays = List.of(new Tray(), new Tray(), new Tray(), new Tray());
    }

    static final class Visitor {
        int cell = DOOR;
        int target = -1;
        int budget;
        int visits;
        int minCount, maxCount;
        boolean purchased;
        String kind;

        Visitor(String kind, int budget, int visits) {
            this.kind = kind;
            this.budget = budget;
            this.visits = visits;
        }
    }

    record Report(
            int day,
            int guests,
            int buyers,
            int sold,
            int waste,
            long sales,
            long costs,
            long fees,
            long net,
            String grade) {}

    static final class Shop {
        String name;
        int site = -1,
                freeRacks = 2,
                freeWalls = 20,
                slots = 1,
                capacity = 100,
                inspection = 1,
                oven = -1;
        int debt, borrowed, reputation;

        void loan(int amount) {
            if (amount > 0) {
                if (borrowed + amount > 300000 || debt + amount > 1000000) {
                    news = "대출 한도 초과";
                    return;
                }
                borrowed += amount;
            } else amount = -(int) Math.min(money, Math.min(debt, -amount));
            debt += amount;
            money += amount;
            news = "남은 대출 " + debt + "원";
        }

        long money = 74500, sales, spent;
        int guests, buyers, sold, waste;
        int saleTicks, saleCell, saleValue;

        boolean recommends(int id) {
            if (site < 0) return false;
            return switch (site / 4) {
                case 0 -> id == 2;
                case 1 -> id == 0 || id == 1;
                default -> id == 3;
            };
        }

        int firstBread() {
            for (Rack r : racks.values())
                for (Tray t : r.trays) if (t.type >= 0 && t.stock < capacity) return t.type;
            return -1;
        }

        boolean chef, tout, ready, out;
        String news = "원하는 부지를 선택하세요";
        final boolean[] known = new boolean[12];
        final int[] xp = new int[12];
        final Map<Integer, Build> floor = new HashMap<>();
        final Map<Integer, Rack> racks = new LinkedHashMap<>();
        final List<Visitor> visitors = new ArrayList<>();
        final List<Report> reports = new ArrayList<>();

        Shop(String name) {
            this.name = name;
            Arrays.fill(known, 0, 4, true);
        }

        int price(int id) {
            return MENU.get(id).price(xp[id]);
        }

        int design() {
            return floor.values().stream().mapToInt(Build::score).sum();
        }

        boolean pay(long amount) {
            if (amount < 0 || amount > money) {
                news = "자금이 부족합니다";
                return false;
            }
            money -= amount;
            spent += amount;
            return true;
        }

        boolean study(int id) {
            if (known[id]) return true;
            int other =
                    switch (id) {
                        case 6 -> 7;
                        case 7 -> 6;
                        case 9 -> 10;
                        case 10 -> 9;
                        default -> -1;
                    };
            if (other >= 0 && known[other]) {
                news = MENU.get(other).name() + " 연구와 중복 불가";
                return false;
            }
            if (!pay(MENU.get(id).research())) return false;
            known[id] = true;
            news = MENU.get(id).name() + " 연구 완료";
            return true;
        }

        int cost(Build b) {
            return (b == Build.WALL && freeWalls > 0) || (b == Build.SHELF && freeRacks > 0)
                    ? 0
                    : b.cost;
        }

        void build(int pos, Build b) {
            if (pos < 0 || pos >= 36 || pos == DOOR || floor.containsKey(pos)) return;
            int price = cost(b);
            floor.put(pos, b);
            if (b == Build.SHELF) racks.put(pos, new Rack());
            if (racks.keySet().stream().anyMatch(k -> next(DOOR, k) < 0) || !pay(price)) {
                if (money >= price) news = "입구에서 진열대까지 통로를 남겨 주세요";
                floor.remove(pos);
                racks.remove(pos);
                return;
            }
            if (price == 0) {
                if (b == Build.WALL) freeWalls--;
                else freeRacks--;
            }
            news = b.title + " 배치 완료";
        }

        void remove(int pos) {
            Rack rack = racks.get(pos);
            if (rack != null && rack.trays.stream().anyMatch(t -> t.stock > 0)) {
                news = "재고가 있는 진열대입니다";
                return;
            }
            Build b = floor.remove(pos);
            if (b == Build.SHELF) {
                racks.remove(pos);
                freeRacks++;
            }
            if (b == Build.WALL) freeWalls++;
            if (b != null) news = b.title + " 철거 완료";
        }

        boolean register(int pos, int slot, int id) {
            Rack r = racks.get(pos);
            if (r == null || slot < 0 || slot >= slots || !known[id]) return false;
            Tray t = r.trays.get(slot);
            if (t.type != id && t.stock > 0) {
                news = "기존 빵을 먼저 판매하거나 폐기하세요";
                return false;
            }
            t.type = id;
            news = MENU.get(id).name() + " 진열 등록";
            return true;
        }

        boolean stocked(boolean full) {
            return !racks.isEmpty()
                    && racks.values().stream()
                            .allMatch(
                                    r ->
                                            r.trays.stream()
                                                    .anyMatch(
                                                            t ->
                                                                    t.type >= 0
                                                                            && (!full
                                                                                    || t.stock
                                                                                            >= capacity)));
        }

        boolean bake(int id) {
            if (id < 0 || !known[id]) return false;
            int batch = 4 * inspection;
            for (Rack rack : racks.values())
                for (Tray t : rack.trays) {
                    if (t.type != id || t.stock >= capacity) continue;
                    int yield = MENU.get(id).yieldCount();
                    int amount = Math.min(capacity - t.stock, batch * yield);
                    long fee = (long) price(id) * ((amount + yield - 1) / yield) / 4;
                    if (!pay(fee)) return false;
                    t.stock += amount;
                    xp[id]++;
                    news = MENU.get(id).name() + " +" + amount + "개";
                    return true;
                }
            news = "빈 진열 칸에 해당 빵을 등록하세요";
            return false;
        }

        void autoBake() {
            for (Rack r : racks.values())
                for (Tray t : r.trays)
                    if (t.type >= 0 && t.stock < capacity && bake(t.type)) return;
        }

        static int distance(int a, int b) {
            return Math.abs(a / 9 - b / 9) + Math.abs(a % 9 - b % 9);
        }

        // Find the first step to a walkable square next to a shelf.
        int next(int start, int goal) {
            int[] first = new int[36], q = new int[36];
            Arrays.fill(first, -1);
            int size = 1;
            q[0] = start;
            first[start] = start;
            for (int i = 0; i < size; i++) {
                int cell = q[i];
                if (distance(cell, goal) == 1) return first[cell];
                for (int d : STEPS) {
                    int z = cell + d;
                    if (z < 0
                            || z >= 36
                            || distance(cell, z) != 1
                            || first[z] >= 0
                            || floor.containsKey(z)) continue;
                    first[z] = cell == start ? z : first[cell];
                    q[size++] = z;
                }
            }
            return -1;
        }

        private static final int[] STEPS = {-9, -1, 1, 9};

        void upgrade(int code) {
            switch (code) {
                case 0 -> {
                    if (slots < 4 && pay(1000000)) {
                        slots++;
                        news = "진열 슬롯 확장 완료";
                    }
                }
                case 1 -> {
                    if (capacity < 500 && pay(500000)) {
                        capacity += 100;
                        news = "보관함 확장 완료";
                    }
                }
                case 2 -> {
                    if (!chef && pay(700000)) {
                        chef = true;
                        news = "요리사 고용 완료";
                    }
                }
                case 3 -> {
                    if (!tout && pay(700000)) {
                        tout = true;
                        news = "호객 직원 고용 완료";
                    }
                }
                case 4 -> {
                    chef = false;
                    news = "요리사 해고";
                }
                case 5 -> {
                    tout = false;
                    news = "호객 직원 해고";
                }
                default -> throw new IllegalArgumentException();
            }
        }
    }

    final Map<UUID, Shop> shops = new LinkedHashMap<>();
    final RandomGenerator rng;
    final BoutiqueCustomers customers;
    Phase phase = Phase.WAIT;
    int day, remaining, event, featured;
    int last = 12;

    BakeryGame(RandomGenerator rng) {
        this.rng = rng;
        customers = new BoutiqueCustomers(this);
    }

    boolean add(UUID id, String name) {
        if (phase != Phase.WAIT || shops.size() >= 12 || shops.containsKey(id)) return false;
        shops.put(id, new Shop(name));
        return true;
    }

    int vacant() {
        var free = new ArrayList<Integer>();
        for (int i = 0; i < 12; i++) free.add(i);
        for (Shop other : shops.values()) free.remove(Integer.valueOf(other.site));
        return free.isEmpty() ? -1 : free.get(rng.nextInt(free.size()));
    }

    boolean choose(Shop s, int site) {
        if (phase != Phase.SITE
                || s.site >= 0
                || site < 0
                || site >= 12
                || shops.values().stream().anyMatch(other -> other.site == site)) return false;
        s.site = site;
        return true;
    }

    void start() {
        if (phase == Phase.WAIT && !shops.isEmpty()) enter(Phase.SITE, 90, "빈 부지를 선택하세요");
    }

    void enter(Phase next, int seconds, String msg) {
        phase = next;
        remaining = seconds * 10;
        for (Shop s : shops.values()) {
            s.ready = false;
            s.oven = -1;
            s.saleTicks = 0;
            if (!s.out) s.news = msg;
        }
    }

    boolean canEdit() {
        return phase == Phase.FIT || phase == Phase.PREP || phase == Phase.REST;
    }

    String headline() {
        return EVENTS.get(event) + (event == 11 ? " · " + MENU.get(featured).name() : "");
    }

    int goal() {
        return switch (day) {
            case 3 -> 20;
            case 6 -> 60;
            case 9 -> 200;
            default -> 0;
        };
    }

    void open() {
        day++;
        event = day >= 2 && goal() == 0 && rng.nextInt(100) < 60 ? rng.nextInt(1, 16) : 0;
        featured = rng.nextInt(11);
        enter(Phase.OPEN, 90, headline());
        for (Shop s : shops.values()) {
            if (s.out) continue;
            s.borrowed = 0;
            s.debt += s.debt * 279 / 1000;
            if (s.debt >= 1500000) {
                s.out = true;
                s.news = "부도 · 대출 잔액 150만원 이상";
            }
        }
    }

    void step() {
        if (phase == Phase.WAIT || phase == Phase.END) return;
        if (shops.values().stream().allMatch(s -> s.out)) {
            enter(Phase.END, 0, "종료");
            return;
        }
        remaining--;
        boolean all = true;
        for (Shop s : shops.values()) {
            if (s.out) continue;
            if (phase == Phase.OPEN) {
                if (s.saleTicks > 0) s.saleTicks--;
                if (remaining > 0) customers.arrive(s);
                if (remaining % 4 == 0) customers.walk(s);
                if (s.chef && remaining % 5 == 0) s.autoBake();
            }
            if ((phase == Phase.PREP || phase == Phase.REST)
                    && remaining % 5 == 0
                    && s.oven >= 0
                    && !s.bake(s.oven)) s.oven = -1;
            all &=
                    switch (phase) {
                        case SITE -> s.site >= 0;
                        case FIT -> s.stocked(false);
                        case PREP -> s.stocked(true) || s.ready;
                        case REST -> s.ready;
                        case OPEN -> s.visitors.isEmpty();
                        default -> false;
                    };
        }
        if (phase == Phase.OPEN) {
            if (remaining <= 0 && (all || remaining <= -160)) closeDay();
            return;
        }
        if (!all && remaining > 0) return;
        switch (phase) {
            case SITE -> {
                for (Shop s : shops.values()) if (!s.out && s.site < 0) choose(s, vacant());
                enter(Phase.FIT, 120, "진열대를 놓고 빵을 등록하세요");
            }
            case FIT -> enter(Phase.PREP, 90, "오븐에서 진열한 빵을 구우세요");
            case PREP -> enter(Phase.COUNT, 10, "잠시 후 첫 영업을 시작합니다");
            case REST, COUNT -> open();
            default -> throw new IllegalStateException();
        }
    }

    void closeDay() {
        for (Shop s : shops.values()) {
            if (s.out) continue;
            s.visitors.clear();
            int score = s.design() + s.sold / 150 - s.waste / 20;
            long fees = 0;
            if (day >= 2) {
                for (Rack rack : s.racks.values())
                    for (Tray t : rack.trays) {
                        if (t.stock == 0) continue;
                        double lost = t.stock * (event == 2 ? 1 : rng.nextDouble(.20, .50));
                        s.waste += (int) lost;
                        t.stock -= (int) lost;
                        fees += (long) (lost * s.price(t.type));
                    }
                if (day <= 12 && day % 3 == 0) fees += (long) (s.sales * rng.nextDouble(.30, .40));
                if (s.chef) fees += s.sales / 5;
                if (s.tout) fees += s.sales / 10;
                if (event == 9) fees *= 4;
                if (event == 10) fees += (long) (s.sales * rng.nextDouble(.20, .40));
            }
            s.money -= fees;
            if (s.money < 0) s.money = event == 2 ? rng.nextInt(2000, 5001) : 0;
            boolean pass = goal() > 0 && score >= goal();
            if (pass) s.inspection *= 2;
            String grade =
                    goal() == 0 ? "평가 없음" : (pass ? "합격 · 생산 2배 " : "불합격 ") + score + "/" + goal();
            s.reports.add(
                    new Report(
                            day,
                            s.guests,
                            s.buyers,
                            s.sold,
                            s.waste,
                            s.sales,
                            s.spent,
                            fees,
                            s.sales - s.spent - fees,
                            grade));
            s.sales = 0;
            s.spent = 0;
            s.waste = 0;
            s.guests = 0;
            s.buyers = 0;
            s.sold = 0;
        }
        event = 0;
        if (day == last) enter(Phase.END, 0, "마지막 날 보유 금액 순위");
        else enter(Phase.REST, 90, "결산을 확인하고 다음 영업을 준비하세요");
    }

    List<Shop> ranking() {
        return shops.values().stream()
                .sorted(
                        Comparator.comparing((Shop s) -> s.out)
                                .thenComparing(
                                        Comparator.comparingLong((Shop s) -> s.money).reversed()))
                .toList();
    }
}
