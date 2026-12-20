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
        final String kind;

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
    Phase phase = Phase.WAIT;
    int day, remaining, event, featured;
    int last = 12;

    BakeryGame(RandomGenerator rng) {
        this.rng = rng;
    }

    boolean add(UUID id, String name) {
        if (phase != Phase.WAIT || shops.size() >= 12 || shops.containsKey(id)) return false;
        shops.put(id, new Shop(name));
        return true;
    }

    boolean choose(Shop s, int site) {
        if (phase != Phase.SITE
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
                if (remaining > 0) arrive(s);
                if (remaining % 4 == 0) walk(s);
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
                for (Shop s : shops.values())
                    if (s.site < 0) {
                        s.out = true;
                        s.news = "시간 안에 부지를 선택하지 못했습니다";
                    }
                enter(Phase.FIT, 120, "진열대를 놓고 빵을 등록하세요");
            }
            case FIT -> enter(Phase.PREP, 90, "오븐에서 진열한 빵을 구우세요");
            case PREP -> enter(Phase.COUNT, 10, "잠시 후 첫 영업을 시작합니다");
            case REST, COUNT -> open();
            default -> throw new IllegalStateException();
        }
    }

    private void arrive(Shop s) {
        if (s.racks.isEmpty()) return;
        int base = event == 1 ? 60 : event == 3 ? 1 : 30;
        int rep = s.reputation;
        int boost = rep / (rep >= 100 ? 6 : rep >= 50 ? 4 : 2) + s.design() / (rep >= 50 ? 3 : 2);
        int pool = rep >= 250 ? 15 : rep >= 150 ? 13 : rep >= 35 ? 9 : 4;
        if (rng.nextInt(day <= 2 ? 1200 : 1500) >= base + boost) return;
        int normal = rng.nextInt(1, pool + 1);
        int customer =
                switch (event) {
                    case 4 -> rng.nextInt(1, 5);
                    case 5 -> rng.nextInt(5, 8);
                    case 6 -> rng.nextInt(8, 10);
                    case 7 -> 100;
                    case 8 -> rng.nextInt(100) < 15 ? 101 : normal;
                    case 12 -> rng.nextInt(100) < 15 ? 103 : normal;
                    case 13 -> rng.nextInt(100) == 0 ? 104 : normal;
                    case 14 -> 105;
                    case 15 -> rng.nextInt(100) < 15 ? 106 : normal;
                    default -> normal;
                };
        Visitor v = guest(customer);
        v.target = new ArrayList<>(s.racks.keySet()).get(rng.nextInt(s.racks.size()));
        s.guests++;
        s.visitors.add(v);
    }

    private Visitor guest(int id) {
        String gender = (id <= 7 || id == 10 || id == 11 || id == 14) ? "남성" : "여성";
        if (id <= 4) return profile("어린이", 2000, 20000, 1, 2, 4);
        if (id <= 9) return profile(gender, 10000, 50000, 2, 5, 10);
        if (id <= 13) return profile("중년 " + gender, 25000, 100000, 2, 8, 15);
        if (id <= 15) return profile("부유한 " + gender, 70000, 250000, 5, 15, 30);
        return switch (id) {
            case 100 -> profile("주부", 10000, 50000, 2, 4, 7);
            case 101 -> profile("도둑", 99999, 999999, 1, 10, 50);
            case 103 -> profile("마니아", 70000, 250000, 3, 10, 20);
            case 104 -> profile("귀빈", 999999, 9999999, 3, 10, 30);
            case 105 -> profile("투자자", 999999, 9999999, 3, 10, 20);
            default -> profile("디자이너", 999999, 9999999, 3, 10, 20);
        };
    }

    private Visitor profile(String name, int low, int high, int min, int middle, int max) {
        Visitor v = new Visitor(name, rng.nextInt(low, high + 1), rng.nextInt(2, 5));
        v.minCount = rng.nextInt(min, middle + 1);
        v.maxCount = rng.nextInt(middle, max + 1);
        return v;
    }

    private void walk(Shop s) {
        for (var it = s.visitors.iterator(); it.hasNext(); ) {
            Visitor v = it.next();
            int move = s.next(v.cell, v.target);
            if (move < 0) {
                it.remove();
                continue;
            }
            if (move != v.cell) {
                v.cell = move;
                continue;
            }
            buy(s, v);
            if (--v.visits <= 0 || s.racks.size() < 2 || v.budget < 1500) {
                it.remove();
                continue;
            }
            List<Integer> options = new ArrayList<>(s.racks.keySet());
            options.remove(Integer.valueOf(v.target));
            v.target = options.get(rng.nextInt(options.size()));
        }
    }

    private void buy(Shop s, Visitor v) {
        Rack shelf = s.racks.get(v.target);
        if (shelf == null) return;
        int bonus = 0;
        for (var e : s.floor.entrySet())
            if (Shop.distance(v.cell, e.getKey()) <= 2) bonus += e.getValue().score() * 3;

        for (int i = 0; i < s.slots; i++) {
            Tray tray = shelf.trays.get(i);
            if (tray.stock == 0) continue;
            Bread b = MENU.get(tray.type);
            boolean preferred =
                    b.preference().equals("전체")
                            || v.kind.endsWith(b.preference())
                            || (b.preference().equals("성인") && !v.kind.equals("어린이"));
            int chance =
                    (i == 0 ? 50 : i == 1 ? 35 : 20)
                            + (preferred ? 30 : 0)
                            + (s.tout ? 15 : 0)
                            + Math.min(bonus, 14);
            if (rng.nextInt(100) >= chance) continue;
            int price = s.price(tray.type) * (event == 11 && featured == tray.type ? 2 : 1);
            int count =
                    Math.min(
                            Math.min(tray.stock, v.budget / price),
                            rng.nextInt(v.minCount, v.maxCount + 1) * b.yieldCount());
            if (count < 1) continue;
            tray.stock -= count;
            if (v.kind.equals("도둑")) {
                s.news = "도둑이 " + b.name() + " " + count + "개를 가져갔습니다";
                v.visits = 0;
                return;
            }
            int total = count * price;
            if (!v.purchased) {
                s.buyers++;
                s.reputation++;
            }
            v.purchased = true;
            v.budget -= total;
            s.sold += count;
            s.sales += total;
            s.money += total;
            s.news = v.kind + " · " + b.name() + " " + count + "개 · +" + total + "원";
            return;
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
