package wiki.creeper.harbor.fishing.trap;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import wiki.creeper.harbor.common.db.SqlConsumer;

/** Durable manual harvests and removals. Share the automatic retrieval's receipt keys. */
final class TrapPayout {
    static final String SOURCE = "trap_retrieve";

    private TrapPayout() {}

    record Letter(String ref, SqlConsumer insert) {}

    static String fishRef(long id, TrapCatch entry) {
        return "trap:" + id + ":" + entry.uid();
    }

    static String boxRef(long id, int slot) {
        return "trapbox:" + id + ":" + slot;
    }

    static List<TrapCatch> select(
            List<TrapCatch> entries, int room, Predicate<TrapCatch> supported) {
        var seen = new HashSet<String>();
        return entries.stream()
                .filter(supported)
                .filter(entry -> seen.add(entry.uid()))
                .limit(Math.max(0, room))
                .toList();
    }

    /** Use the locked row as the authority, even when the client submitted a stale menu. */
    static List<TrapCatch> harvest(
            Connection c, long trapId, UUID owner, Map<TrapCatch, Letter> prepared, Instant now)
            throws SQLException {
        var ids = prepared.keySet().stream().map(TrapCatch::uid).collect(Collectors.toSet());
        var taken = TrapRepository.take(c, trapId, owner, ids, now);
        for (var entry : taken) {
            var letter = prepared.get(entry);
            if (letter == null || !ids.remove(entry.uid())) {
                throw new SQLException("Trap catch changed while preparing its receipt");
            }
            letter.insert().accept(c);
        }
        return taken;
    }

    /** A stale bait count must roll back deletion, not mail the old count. */
    static boolean remove(Connection c, TrapRow expected, List<Letter> prepared)
            throws SQLException {
        if (prepared.isEmpty() || !expected.contents().isEmpty()) return false;
        int bait = TrapRepository.deleteEmpty(c, expected.id(), expected.owner());
        if (bait < 0) return false;
        if (bait != expected.bait()) throw new SQLException("Trap bait changed during removal");
        for (var letter : prepared) letter.insert().accept(c);
        return true;
    }

    /** One claim at a time per recipient. The next claim must wait for Core's trade guard. */
    static CompletableFuture<Boolean> deliver(
            List<Letter> letters,
            Function<String, CompletableFuture<Boolean>> claim,
            Executor main) {
        var chain = CompletableFuture.completedFuture(true);
        for (var letter : letters) {
            chain =
                    chain.thenComposeAsync(
                            all -> claim.apply(letter.ref()).thenApply(ok -> ok && all), main);
        }
        return chain;
    }
}
