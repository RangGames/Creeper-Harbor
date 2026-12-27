package wiki.creeper.harbor.core.player;

import java.lang.System.Logger.Level;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** A single blocking renewal at a time, independent of ticks and the virtual task backlog. */
final class SessionRenewal implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger("Harbor/Session");
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().name("harbor-session-renewal").daemon(true).factory());

    void start(Duration interval, Runnable renew) {
        long millis = interval.toMillis();
        var _ =
                timer.scheduleWithFixedDelay(
                        () -> {
                            try {
                                renew.run();
                            } catch (RuntimeException error) {
                                // A failed iteration must not cancel the periodic task.
                                LOG.log(Level.WARNING, "세션 잠금 갱신 중 오류", error);
                            }
                        },
                        millis,
                        millis,
                        TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        timer.shutdownNow();
        timer.close();
    }
}
