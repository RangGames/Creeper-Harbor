package wiki.creeper.harbor.core.relay;

/** Main-thread deadlines use the same clock as command snapshot expiration. */
final class DirectorySchedule {
    static final long RETRY_MS = 5_000L;
    private long published;
    private long read;
    private long retryAt;
    private boolean reading;
    private boolean requested = true;

    boolean publishDue(long now, long interval) {
        return published == 0 || now < published || now - published >= interval;
    }

    void published(long now) {
        published = now;
    }

    void request() {
        requested = true;
    }

    /** Read twice per publishing interval. Missed ticks no longer add a full cycle of drift. */
    boolean begin(long now, long interval) {
        if (reading || (now < retryAt && retryAt - now <= RETRY_MS)) return false;
        if (!requested && now >= read && now - read < interval / 2) return false;
        requested = false;
        reading = true;
        retryAt = now + RETRY_MS;
        return true;
    }

    void finish(long now, boolean success) {
        reading = false;
        if (success) read = now;
        else requested = true;
    }
}
