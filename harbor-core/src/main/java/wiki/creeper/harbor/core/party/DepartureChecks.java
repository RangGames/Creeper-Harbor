package wiki.creeper.harbor.core.party;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Claim the application only if it survived the async privacy check. */
final class DepartureChecks {
    private final Map<UUID, Object> pending = new ConcurrentHashMap<>();

    Object start(UUID applicant) {
        Object ticket = new Object();
        pending.put(applicant, ticket);
        return ticket;
    }

    boolean finish(UUID applicant, Object ticket) {
        return pending.remove(applicant, ticket);
    }

    boolean cancel(UUID applicant) {
        return pending.remove(applicant) != null;
    }

    /** Three rows of posts and one row of applicants share page navigation. */
    static int lastPage(int posts, int applicants) {
        return Math.max((posts - 1) / 21, (applicants - 1) / 7);
    }
}
