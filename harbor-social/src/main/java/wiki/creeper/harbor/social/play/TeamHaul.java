package wiki.creeper.harbor.social.play;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** One encounter on the main thread. The initial catch and its rewards are never held here. */
final class TeamHaul {
    static final int CAPACITY = 4;
    static final int STAGES = 3;

    enum Result {
        STALE,
        RETRY,
        WAIT,
        READY,
        NEXT,
        LANDED
    }

    private final List<UUID> players = new ArrayList<>();
    private final Map<UUID, Long> retry = new HashMap<>();
    private final Set<UUID> ready = new HashSet<>();
    private final int[] targets = new int[CAPACITY];
    final String token = UUID.randomUUID().toString();
    final String species;
    final int radius;
    private final long roundMillis;
    private int stage;
    private long deadline;

    TeamHaul(UUID host, String species, int radius, long deadline, long roundMillis) {
        players.add(host);
        this.species = species;
        this.radius = radius;
        this.deadline = deadline;
        this.roundMillis = roundMillis;
    }

    List<UUID> crew() {
        return List.copyOf(players);
    }

    UUID host() {
        return players.getFirst();
    }

    int role(UUID id) {
        return players.indexOf(id);
    }

    int stage() {
        return stage;
    }

    boolean waiting(UUID id) {
        return ready.contains(id);
    }

    int target(UUID id) {
        return targets[role(id)];
    }

    boolean expired(long now) {
        return now >= deadline;
    }

    long seconds(long now) {
        return Math.max(0, (deadline - now + 999) / 1000);
    }

    boolean current(String ticket, int round, long now) {
        return token.equals(ticket) && stage == round && stage <= STAGES && !expired(now);
    }

    boolean recruiting() {
        return stage == 0;
    }

    boolean join(UUID id, long now) {
        if (expired(now) || !recruiting() || players.size() >= CAPACITY || players.contains(id))
            return false;
        players.add(id);
        return true;
    }

    boolean leaveLobby(UUID id) {
        return recruiting() && !host().equals(id) && players.remove(id);
    }

    boolean start(UUID actor, long now) {
        if (!recruiting() || !host().equals(actor) || expired(now) || players.size() < 2)
            return false;
        advance(now);
        return true;
    }

    private void advance(long now) {
        ready.clear();
        retry.clear();
        stage++;
        deadline = now + roundMillis;
        for (int i = 0; i < players.size(); i++)
            targets[i] = ThreadLocalRandom.current().nextInt(2);
    }

    Result move(UUID actor, String ticket, int round, int choice, long now) {
        if (!current(ticket, round, now)
                || recruiting()
                || !players.contains(actor)
                || ready.contains(actor)
                || choice < 0
                || choice > 1) return Result.STALE;
        if (now < retry.getOrDefault(actor, 0L)) return Result.WAIT;
        if (target(actor) != choice) {
            retry.put(actor, now + 1500);
            return Result.RETRY;
        }
        ready.add(actor);
        if (ready.size() != players.size()) return Result.READY;
        if (stage == STAGES) {
            stage++;
            return Result.LANDED;
        }
        advance(now);
        return Result.NEXT;
    }
}
