package wiki.creeper.harbor.social.play;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One reservation per guest and per physical serving. Main thread only. */
final class TableSeats {
    private final UUID host;
    private final @Nullable UUID invited;
    private final long until;
    private final int portions;
    private final Set<UUID> served = new HashSet<>();
    private boolean serving;

    TableSeats(UUID host, @Nullable UUID invited, long until, int portions) {
        this.host = host;
        this.invited = invited;
        this.until = until;
        this.portions = invited == null ? portions : Math.min(1, portions);
    }

    int remaining() {
        return portions - served.size();
    }

    boolean invited(UUID player) {
        return player.equals(invited);
    }

    boolean open(long now) {
        return now < until && remaining() > 0;
    }

    boolean available(UUID guest, long now) {
        return !serving
                && open(now)
                && !host.equals(guest)
                && (invited == null || invited.equals(guest))
                && !served.contains(guest);
    }

    boolean begin(UUID guest, long now) {
        if (!available(guest, now)) return false;
        serving = true;
        served.add(guest);
        return true;
    }

    void finish(UUID guest, boolean consumed) {
        if (!consumed) served.remove(guest);
        serving = false;
    }
}
