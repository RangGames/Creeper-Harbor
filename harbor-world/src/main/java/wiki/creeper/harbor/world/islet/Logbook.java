package wiki.creeper.harbor.world.islet;

import java.util.HashMap;
import java.util.Map;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.PlayerComponent;

/** Bounded journal: one 64-bit mask per slot, independent of the number of historical rounds. */
record Logbook(Map<String, Long> values) {
    static final int DISCOVER = 8, FIRST = 9, FISHED = 10, FINDER = 11;
    static final Logbook EMPTY = new Logbook(Map.of());

    Logbook {
        values = Map.copyOf(values);
    }

    static final PlayerComponent<Logbook> DATA =
            new PlayerComponent<>(
                    "islet_book",
                    (c, id, season) -> {
                        try (var q =
                                c.prepareStatement(
                                        "SELECT journal FROM world_islet_books WHERE uuid=?")) {
                            q.setObject(1, id);
                            try (var r = q.executeQuery()) {
                                return r.next()
                                        ? Json.GSON.fromJson(r.getString(1), Logbook.class)
                                        : EMPTY;
                            }
                        }
                    },
                    (c, id, season, book) -> {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO world_islet_books(uuid,journal) VALUES(?,?) ON DUPLICATE KEY UPDATE journal=VALUES(journal)")) {
                            q.setObject(1, id);
                            q.setString(2, Json.GSON.toJson(book));
                            q.executeUpdate();
                        }
                    });

    long count(String key) {
        return values.getOrDefault(key, 0L);
    }

    Logbook add(String key, long amount) {
        var next = new HashMap<>(values);
        next.put(key, Math.addExact(count(key), amount));
        return new Logbook(next);
    }

    private long bits(Island a) {
        return count("gen" + a.slot()) == a.seed() ? count("bits" + a.slot()) : 0;
    }

    boolean has(Island a, int site) {
        return (bits(a) & (1L << site)) != 0;
    }

    Logbook claim(Island a, int site) {
        if (has(a, site)) throw new IllegalStateException("Duplicate island claim");
        var next = new HashMap<>(values);
        next.put("gen" + a.slot(), a.seed());
        next.put("bits" + a.slot(), bits(a) | (1L << site));
        return new Logbook(next);
    }
}
