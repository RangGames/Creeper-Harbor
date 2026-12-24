package wiki.creeper.harbor.fishing.roll;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import wiki.creeper.harbor.common.id.FishId;

/** Main-thread, per-session history of successful rod catches. */
public final class CatchHistory {
    private record Catch(FishId fish, Instant expires) {}

    private final ArrayDeque<Catch> recent = new ArrayDeque<>();

    public void landed(FishId fish, Instant now) {
        recent.addFirst(new Catch(fish, now.plusSeconds(300)));
        if (recent.size() > 3) recent.removeLast();
    }

    public Map<FishId, Double> weights(Instant now) {
        while (!recent.isEmpty() && !recent.getLast().expires().isAfter(now)) recent.removeLast();
        if (recent.isEmpty()) return Map.of();
        Map<FishId, Double> result = new HashMap<>();
        int position = 0;
        for (var entry : recent) {
            double factor =
                    switch (position++) {
                        case 0 -> 0.2;
                        case 1 -> 0.55;
                        default -> 0.8;
                    };
            result.merge(entry.fish(), factor, (a, b) -> a * b);
        }
        return result;
    }
}
