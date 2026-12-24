package wiki.creeper.harbor.economy.service;

import java.util.Locale;
import wiki.creeper.harbor.common.content.type.Balance;

/** Cooking rhythm, scoring and lifetime progression. No Bukkit dependencies. */
final class CookRules {
    private CookRules() {}

    enum Method {
        GRILL("굽기", "금색 구간에서 웅크리기로 뒤집기", 3, 42),
        CUT("손질", "칼이 가운데 올 때 웅크리기로 썰기", 5, 24),
        BOIL("끓이기", "웅크리기로 가열 · 초록 온도 유지", 1, 160),
        FRY("튀기기", "거품이 차면 웅크리기로 건지기", 4, 32),
        BREW("우리기", "진한 색이 되면 웅크리기로 거르기", 1, 120),
        SMOKE("훈제", "웅크리기로 불 지피기 · 약불 유지", 1, 220);
        final String label;
        final String hint;
        final int rounds;
        final int period;

        Method(String label, String hint, int rounds, int period) {
            this.label = label;
            this.hint = hint;
            this.rounds = rounds;
            this.period = period;
        }

        boolean heat() {
            return this == BOIL || this == SMOKE;
        }

        int target(int round) {
            return switch (this) {
                case GRILL -> round % 2 == 0 ? 65 : 40;
                case CUT -> 50;
                case BOIL -> 65;
                case FRY -> 58 + (round * 13) % 30;
                case BREW -> 82;
                case SMOKE -> 34;
            };
        }
    }

    record Dish(
            Method method, int required, String effect, java.util.Optional<Sashimi.Style> style) {
        static Dish of(Balance balance, String key) {
            String path = "kitchen.recipes." + key.substring(key.lastIndexOf('/') + 1) + ".";
            Method method;
            try {
                method =
                        Method.valueOf(
                                balance.string(path + "method")
                                        .orElse("grill")
                                        .toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                method = Method.GRILL;
            }
            return new Dish(
                    method,
                    wiki.creeper.harbor.economy.content.RecipeDef.cookingLevel(balance, key),
                    balance.string(path + "effect").orElse("허기 회복"),
                    method == Method.CUT
                            ? Sashimi.Style.find(key.substring(key.lastIndexOf('/') + 1))
                            : java.util.Optional.empty());
        }
    }

    static int level(int count) {
        return Math.min(50, 1 + (int) Math.sqrt(Math.max(0, count) * 5.0));
    }

    static int stars(double fish, double skill, int level) {
        return Math.clamp(
                Math.round(.4 * fish + .4 * (1 + 4 * skill) + .2 * (1 + (level - 1) * 4 / 49.0)),
                1,
                5);
    }

    static final class Round {
        final Method method;
        int elapsed;
        int heat = 42;
        int presses;
        int last = -1;
        int score;

        Round(Method method) {
            this.method = method;
        }

        int round() {
            return elapsed / method.period;
        }

        boolean done() {
            return elapsed >= method.rounds * method.period;
        }

        int position() {
            if (method.heat()) return heat;
            int v = elapsed % method.period * 100 / (method.period - 1);
            return method == Method.GRILL && round() % 2 == 1 ? 100 - v : v;
        }

        int distance() {
            return Math.abs(position() - method.target(round()));
        }

        boolean press() {
            if (done() || method.heat() || last == round()) return false;
            last = round();
            presses++;
            score += Math.clamp(100 - 4 * Math.max(0, distance() - 10), 0, 100);
            return true;
        }

        void advance(boolean sneaking) {
            if (done()) return;
            if (method.heat()) {
                heat = Math.clamp(heat + (sneaking ? 2 : -1), 0, 100);
                if (sneaking) presses++;
                if (distance() <= 10) score++;
            }
            elapsed++;
        }

        double performance() {
            return method.heat()
                    ? Math.min(1, score / (method.period * .75))
                    : score / (100.0 * method.rounds);
        }
    }
}
