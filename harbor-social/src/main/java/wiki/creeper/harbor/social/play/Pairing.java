package wiki.creeper.harbor.social.play;

import java.util.*;
import java.util.function.BiPredicate;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.social.Pair;

/** Local, reciprocal sessions. Requests are bound to a single ticket. */
final class Pairing {
    record Request(UUID sender, UUID ticket, long expires) {}

    enum Kind {
        IDLE,
        RECEIVED,
        SENT,
        SEARCHING,
        PAIRED
    }

    // The identity of a displayed action must survive neither a replacement invitation nor a
    // rematch.
    record Session(Kind kind, @Nullable UUID peer, UUID ticket, long expires) {
        long seconds(long now) {
            return Math.max(0, (expires - now + 999) / 1000);
        }
    }

    private final Map<UUID, Request> invites = new HashMap<>();
    private final Map<UUID, Session> queue = new LinkedHashMap<>();
    private final Map<UUID, Session> partners = new HashMap<>();
    private final Map<UUID, Long> caught = new HashMap<>();
    private final Map<UUID, String> pending = new HashMap<>();
    private final Map<UUID, Long> greetings = new HashMap<>();
    private final Map<Pair, Long> greeted = new HashMap<>();

    @Nullable UUID partner(UUID player) {
        Session paired = partners.get(player);
        return paired == null ? null : paired.peer();
    }

    Session session(UUID player, long now) {
        expire(now);
        Session paired = partners.get(player);
        if (paired != null) return paired;
        Session searching = queue.get(player);
        if (searching != null) return searching;
        var incoming = invites.get(player);
        if (incoming != null)
            return new Session(Kind.RECEIVED, incoming.sender, incoming.ticket, incoming.expires);
        for (var entry : invites.entrySet()) {
            var r = entry.getValue();
            if (r.sender.equals(player))
                return new Session(Kind.SENT, entry.getKey(), r.ticket, r.expires);
        }
        return new Session(Kind.IDLE, null, player, 0);
    }

    Set<UUID> waiting() {
        return new LinkedHashSet<>(queue.keySet());
    }

    @Nullable Request request(UUID target) {
        return invites.get(target);
    }

    boolean busy(UUID id) {
        return partners.containsKey(id)
                || queue.containsKey(id)
                || invites.containsKey(id)
                || invites.values().stream().anyMatch(v -> v.sender.equals(id));
    }

    @Nullable Request invite(UUID sender, UUID target, long now) {
        expire(now);
        if (sender.equals(target) || busy(sender) || busy(target)) return null;
        var r = new Request(sender, UUID.randomUUID(), now + 30000);
        invites.put(target, r);
        return r;
    }

    boolean answer(UUID target, String token, boolean accept, long now) {
        expire(now);
        var r = invites.get(target);
        if (r == null || !r.ticket.toString().equals(token)) return false;
        invites.remove(target);
        if (accept) link(target, r.sender);
        return true;
    }

    void enqueue(UUID player, long now) {
        if (!busy(player))
            queue.put(player, new Session(Kind.SEARCHING, null, UUID.randomUUID(), now + 120000));
    }

    @Nullable UUID match(UUID id, long now, BiPredicate<UUID, UUID> allowed) {
        expire(now);
        if (!queue.containsKey(id)) return null;
        for (var other : waiting()) {
            if (other.equals(id) || !allowed.test(id, other)) continue;
            queue.remove(id);
            queue.remove(other);
            link(id, other);
            return other;
        }
        return null;
    }

    private void link(UUID a, UUID b) {
        UUID ticket = UUID.randomUUID();
        partners.put(a, new Session(Kind.PAIRED, b, ticket, 0));
        partners.put(b, new Session(Kind.PAIRED, a, ticket, 0));
    }

    @Nullable UUID clear(UUID id) {
        queue.remove(id);
        invites.remove(id);
        invites.values().removeIf(i -> i.sender.equals(id));
        UUID mate = partner(id);
        partners.remove(id);
        if (mate != null) {
            partners.remove(mate);
            greetings.remove(mate);
            caught.remove(mate);
            pending.remove(mate);
        }
        greetings.remove(id);
        caught.remove(id);
        pending.remove(id);
        return mate;
    }

    void expire(long now) {
        invites.values().removeIf(i -> i.expires <= now);
        queue.values().removeIf(session -> session.expires <= now);
        greeted.values().removeIf(expiry -> expiry <= now);
    }

    // Hold the opening catch until both players have actually fished.
    record Catch(UUID actor, String species) {}

    List<Catch> catches(UUID id, String species, long now) {
        UUID mate = partner(id);
        if (mate == null) return List.of();
        caught.put(id, now + 90000);
        if (caught.getOrDefault(mate, 0L) <= now) {
            pending.remove(mate);
            pending.put(id, species);
            return List.of();
        }
        String first = pending.remove(mate);
        var current = new Catch(id, species);
        return first == null ? List.of(current) : List.of(new Catch(mate, first), current);
    }

    enum Greeting {
        WAIT,
        RETURN,
        COOLDOWN
    }

    Greeting greet(UUID id, long now) {
        UUID mate = Objects.requireNonNull(partner(id));
        var pair = Pair.of(id, mate);
        if (greeted.getOrDefault(pair, 0L) > now || greetings.getOrDefault(id, 0L) > now)
            return Greeting.COOLDOWN;
        if (greetings.getOrDefault(mate, 0L) > now) {
            greetings.remove(mate);
            greeted.put(pair, now + 60000);
            return Greeting.RETURN;
        }
        greetings.put(id, now + 30000);
        return Greeting.WAIT;
    }
}
