package wiki.creeper.harbor.quest.logic;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import wiki.creeper.harbor.common.id.QuestId;

/**
 * Board candidate draw (docs 20 6.4 step 1): weighted draw without replacement seeded by hash(uuid,
 * cycle). The same input gives the same list regardless of server or restart.
 */
public final class BoardRoller {

    private BoardRoller() {}

    public record Candidate(QuestId quest, int weight, int rank) {
        public Candidate(QuestId quest, int weight) {
            this(quest, weight, 0);
        }
    }

    public static List<QuestId> pick(UUID player, String cycle, List<Candidate> pool, int count) {
        List<Candidate> left = new ArrayList<>(pool);
        // sort by ID so the result does not depend on input order
        left.sort(Comparator.comparing(c -> c.quest().id()));
        SplittableRandom random = new SplittableRandom(seed(player, cycle));
        List<QuestId> result = new ArrayList<>();
        // Reserve a recommendation from the furthest eligible region and, if possible, a
        // nearby alternative. Existing single-region boards keep their original seeded draw.
        int highest = left.stream().mapToInt(Candidate::rank).max().orElse(0);
        if (count > 0 && highest > 0) {
            draw(left.stream().filter(c -> c.rank() == highest).toList(), left, random, result);
            if (count > 1) {
                List<Candidate> harbor = left.stream().filter(c -> c.rank() == 0).toList();
                if (!harbor.isEmpty()) draw(harbor, left, random, result);
            }
        }
        while (result.size() < count && !left.isEmpty()) {
            draw(left, left, random, result);
        }
        return List.copyOf(result);
    }

    private static void draw(
            List<Candidate> choices,
            List<Candidate> left,
            SplittableRandom random,
            List<QuestId> result) {
        long total = 0;
        for (Candidate c : choices) total += Math.max(1, c.weight());
        long roll = random.nextLong(total);
        Candidate chosen = choices.getLast();
        for (Candidate c : choices) {
            roll -= Math.max(1, c.weight());
            if (roll < 0) {
                chosen = c;
                break;
            }
        }
        result.add(chosen.quest());
        left.remove(chosen);
    }

    /** FNV-1a 64-bit (fixed regardless of JVM). */
    static long seed(UUID player, String cycle) {
        long h = 0xcbf29ce484222325L;
        for (byte b : (player + "|" + cycle).getBytes(StandardCharsets.UTF_8)) {
            h ^= (b & 0xff);
            h *= 0x100000001b3L;
        }
        return h;
    }
}
