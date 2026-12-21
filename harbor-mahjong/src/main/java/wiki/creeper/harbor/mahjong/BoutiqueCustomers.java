package wiki.creeper.harbor.mahjong;

import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.*;
import java.util.random.RandomGenerator;

final class BoutiqueCustomers {
    private final BakeryGame game;
    private final RandomGenerator rng;

    BoutiqueCustomers(BakeryGame game) {
        this.game = game;
        this.rng = game.rng;
    }

    void arrive(Shop s) {
        if (s.racks.isEmpty()) return;
        int base = game.event == 1 ? 60 : game.event == 3 ? 1 : 30;
        int rep = s.reputation;
        int boost = rep / (rep >= 100 ? 6 : rep >= 50 ? 4 : 2) + s.design() / (rep >= 50 ? 3 : 2);
        int pool = rep >= 250 ? 15 : rep >= 150 ? 13 : rep >= 35 ? 9 : 4;
        if (rng.nextInt(game.day <= 2 ? 1200 : 1500) >= base + boost) return;
        int normal = rng.nextInt(1, pool + 1);
        int customer =
                switch (game.event) {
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
        // Proposed mix: preserve budgets and event profiles, vary regular visitors only.
        if (customer < 100 && (game.event < 4 || game.event > 7) && s.site >= 0) {
            int roll = rng.nextInt(4);
            if (s.site < 4 && roll < 3) v.kind = roll == 0 ? "직장인" : "선원";
            else if (s.site >= 8 && roll < 3) v.kind = "어린이";
            else if (customer <= 4 && roll < 2) v.kind = roll == 0 ? "여성" : "남성";
        }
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

    void walk(Shop s) {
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
                            + (s.recommends(tray.type) ? 10 : 0)
                            + (s.tout ? 15 : 0)
                            + Math.min(bonus, 14);
            if (rng.nextInt(100) >= chance) continue;
            int price =
                    s.price(tray.type) * (game.event == 11 && game.featured == tray.type ? 2 : 1);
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
            s.saleCell = v.target;
            s.saleValue = total;
            s.saleTicks = 14;
            s.money += total;
            s.news = v.kind + " · " + b.name() + " " + count + "개 · +" + total + "원";
            return;
        }
    }
}
