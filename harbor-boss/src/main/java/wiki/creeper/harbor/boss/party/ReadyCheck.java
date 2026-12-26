package wiki.creeper.harbor.boss.party;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** One departure, bound to a complete ordered roster. Times are monotonic nanoseconds. */
final class ReadyCheck {
    enum Result {
        WAITING,
        APPROVED,
        DECLINED,
        EXPIRED,
        IGNORED
    }

    private final List<UUID> members;
    private final Set<UUID> accepted = new HashSet<>();
    private final long expires;
    private boolean done;

    ReadyCheck(List<UUID> roster, long expires) {
        members = List.copyOf(roster);
        if (members.isEmpty() || members.size() != new HashSet<>(members).size()) {
            throw new IllegalArgumentException("Missing or duplicate member");
        }
        this.expires = expires;
    }

    List<UUID> members() {
        return members;
    }

    int count() {
        return accepted.size();
    }

    boolean expired(long now) {
        return now - expires >= 0;
    }

    Result answer(UUID id, boolean ready, long now) {
        if (done || !members.contains(id) || accepted.contains(id)) return Result.IGNORED;
        if (expired(now)) return finish(Result.EXPIRED);
        if (!ready) return finish(Result.DECLINED);
        accepted.add(id);
        return accepted.size() == members.size() ? finish(Result.APPROVED) : Result.WAITING;
    }

    private Result finish(Result result) {
        done = true;
        return result;
    }
}
