package wiki.creeper.harbor.boss.party;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Main-thread tickets for async block-list checks on the recruitment board. */
final class DepartureChecks {
    private final Map<UUID, Object> pending = new HashMap<>();

    Object start(UUID applicant) {
        Object ticket = new Object();
        pending.put(applicant, ticket);
        return ticket;
    }

    boolean finish(UUID applicant, Object ticket) {
        return pending.remove(applicant, ticket);
    }

    void cancel(UUID applicant) {
        pending.remove(applicant);
    }

    /** Two lists share the arrows: three rows of posts and one row of applicants. */
    static int lastPage(int posts, int applicants) {
        return Math.max((posts - 1) / 21, (applicants - 1) / 7);
    }
}
