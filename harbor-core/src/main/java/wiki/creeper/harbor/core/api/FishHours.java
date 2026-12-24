package wiki.creeper.harbor.core.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** World ticks with midnight as origin, shared by catch checks and player hints. */
public final class FishHours {
    private FishHours() {}

    private static final List<String> PHASES = List.of("dawn", "day", "dusk", "night");
    private static final int[] START = {5000, 7000, 18000, 19800};

    public static String phase(long ticks) {
        int local = (Math.floorMod(ticks, 24000) + 6000) % 24000;
        for (int i = START.length - 1; i >= 0; i--) if (local >= START[i]) return PHASES.get(i);
        return PHASES.getLast();
    }

    private static String clock(int i) {
        int value = START[i % 4];
        return "%02d:%02d".formatted(value / 1000, (value % 1000) * 60 / 1000);
    }

    public static String display(Collection<String> phases) {
        if (phases.isEmpty() || phases.containsAll(PHASES)) return "00:00~24:00";
        List<String> windows = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            if (!phases.contains(PHASES.get(i)) || phases.contains(PHASES.get((i + 3) % 4)))
                continue;
            int end = i + 1;
            while (phases.contains(PHASES.get(end % 4))) end++;
            windows.add(clock(i) + "~" + clock(end));
        }
        return String.join(", ", windows);
    }
}
