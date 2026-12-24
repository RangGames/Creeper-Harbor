package wiki.creeper.harbor.economy.service;

import java.util.Optional;
import wiki.creeper.harbor.common.content.type.Balance;

/** Three independent draws. Art indices and cut geometry match the sashimi font atlas. */
final class Sashimi {
    record Triple(int first, int second, int third) {
        int get(int n) {
            return switch (n) {
                case 0 -> first;
                case 1 -> second;
                case 2 -> third;
                default -> throw new IndexOutOfBoundsException(n);
            };
        }
    }

    record Style(String key, int art, Triple widths, Triple stops, int tolerance) {
        static final Style PLATTER =
                new Style("sashimi_platter", 0, new Triple(3, 6, 4), new Triple(88, 92, 86), 7);
        static final Style SHAD =
                new Style("bay_slices", 1, new Triple(3, 3, 3), new Triple(95, 95, 95), 8);
        static final Style SNAPPER =
                new Style("snapper_slices", 2, new Triple(5, 5, 5), new Triple(82, 84, 82), 5);
        static final Style JACK =
                new Style("island_sashimi", 3, new Triple(7, 7, 7), new Triple(91, 94, 95), 6);
        static final Style ANCHOVY =
                new Style("star_slice", 4, new Triple(2, 3, 2), new Triple(75, 83, 78), 4);
        static final java.util.List<Style> ALL =
                java.util.List.of(PLATTER, SHAD, SNAPPER, JACK, ANCHOVY);

        static Optional<Style> find(String key) {
            return ALL.stream().filter(s -> s.key.equals(key)).findFirst();
        }
    }

    final Style style;
    private final int period, timeout, widthCost, depthCost;
    private final int[] slices = new int[3];
    private int ticks, started = -1, ready, repeat, held, points;
    private boolean sneak;
    int count, width = 5, used, lastScore;
    String feedback = "";

    Sashimi(Style style, Balance balance, boolean sneaking) {
        this.style = style;
        sneak = sneaking;
        period =
                style.equals(Style.ANCHOVY)
                        ? setting(balance, "fine_ticks", 28)
                        : setting(balance, "draw_ticks", 32);
        timeout = setting(balance, "timeout_ticks", 900);
        widthCost = setting(balance, "width_cost", 20);
        depthCost = setting(balance, "depth_cost", 3);
    }

    private static int setting(Balance b, String key, int fallback) {
        return Math.clamp(b.integer("kitchen.sashimi." + key, fallback), 1, 12000);
    }

    boolean complete() {
        return count == 3;
    }

    boolean expired() {
        return !complete() && ticks >= timeout;
    }

    boolean done() {
        return complete() && ticks >= ready;
    }

    boolean drawing() {
        return started >= 0;
    }

    int slice(int n) {
        return slices[n];
    }

    int target() {
        return style.widths.get(Math.min(count, 2));
    }

    int stop() {
        return style.stops.get(Math.min(count, 2));
    }

    int depth() {
        return drawing() ? Math.min(111, (int) Math.round(100.0 * (ticks - started) / period)) : 0;
    }

    int score() {
        return (int) Math.round(points / 3.0);
    }

    double performance() {
        return points / 300.0;
    }

    boolean showingResult() {
        return ticks < ready;
    }

    void input(boolean left, boolean right, boolean down) {
        int dir = left == right ? 0 : left ? -1 : 1;
        if (!complete() && !drawing() && dir != 0 && dir != held) adjust(dir);
        held = dir;
        if (down != sneak) {
            sneak = down;
            if (down && !complete() && !showingResult()) started = ticks;
            if (!down && drawing()) cut();
        }
    }

    private void adjust(int delta) {
        width = Math.clamp(width + delta, 1, 9);
        repeat = ticks + 8;
    }

    void tick() {
        ticks++;
        if (complete()) return;
        if (drawing()) {
            if (depth() >= 111) cut();
        } else if (held != 0 && ticks >= repeat && !sneak) {
            adjust(held);
            repeat = ticks + 3;
        }
    }

    private void cut() {
        int difference = width - target();
        int offset = depth() - stop();
        int miss = Math.max(0, Math.abs(offset) - style.tolerance);
        lastScore =
                100
                        - Math.min(50, Math.abs(difference) * widthCost)
                        - Math.min(50, miss * depthCost);
        feedback =
                miss > 0
                        ? (offset < 0 ? "early" : "late")
                        : difference == 0 ? "perfect" : difference < 0 ? "thin" : "thick";
        points += lastScore;
        slices[count++] = width;
        used += width;
        started = -1;
        ready = ticks + (complete() ? 22 : 7);
    }
}
