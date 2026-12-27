package wiki.creeper.harbor.core.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SessionRenewalTest {
    @Test
    void renewsWithoutTicksAndSurvivesAnException() throws InterruptedException {
        var attempts = new AtomicInteger();
        var recovered = new CountDownLatch(1);
        try (var renewal = new SessionRenewal()) {
            renewal.start(
                    Duration.ofMillis(10),
                    () -> {
                        if (attempts.incrementAndGet() == 1) {
                            throw new IllegalStateException("Expected test failure");
                        }
                        recovered.countDown();
                    });
            assertTrue(recovered.await(5, TimeUnit.SECONDS));
        }
        assertTrue(attempts.get() >= 2);
    }

    @Test
    void slowRefreshCannotOverlapAndShutdownJoinsWorker() throws InterruptedException {
        var entered = new CountDownLatch(1);
        var overlap = new CountDownLatch(1);
        var stopped = new AtomicBoolean();
        var calls = new AtomicInteger();
        try (var renewal = new SessionRenewal()) {
            renewal.start(
                    Duration.ofMillis(10),
                    () -> {
                        if (calls.incrementAndGet() != 1) overlap.countDown();
                        entered.countDown();
                        try {
                            overlap.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException expected) {
                            Thread.currentThread().interrupt();
                        } finally {
                            stopped.set(true);
                        }
                    });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertFalse(overlap.await(100, TimeUnit.MILLISECONDS));
        }
        assertTrue(stopped.get());
        assertEquals(1, calls.get());
    }
}
