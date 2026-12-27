package wiki.creeper.harbor.common.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import wiki.creeper.harbor.common.redis.DistributedLock;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.redis.RedisConfig;
import wiki.creeper.harbor.common.session.ClaimResult;
import wiki.creeper.harbor.common.session.LockState;
import wiki.creeper.harbor.common.session.SessionLocks;

/** Tests the session lock protocol against a real Redis container. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
class SessionLocksIT {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                    .withExposedPorts(6379);

    static Redis redis;
    static SessionLocks locks;

    @BeforeAll
    static void setUp() {
        redis =
                Redis.connect(
                        new RedisConfig(
                                "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379)));
        locks = new SessionLocks(redis);
    }

    @AfterAll
    static void tearDown() {
        redis.close();
    }

    @Test
    void sessionOperationsStayAvailableWhenNormalWritesAreQueued() {
        UUID owner = UUID.randomUUID();
        UUID away = UUID.randomUUID();
        UUID free = UUID.randomUUID();
        assertEquals(ClaimResult.CLAIMED, locks.claim(away, "other"));
        redis.connection().setAutoFlushCommands(false);
        try {
            assertEquals(ClaimResult.CLAIMED, locks.claim(owner, "main"));
            assertEquals(1, locks.refresh(List.of(owner, away, free), "main"));
            assertEquals(ClaimResult.BUSY, locks.claim(away, "main"));
            assertTrue(locks.inspect(free).isEmpty());
            assertTrue(locks.release(owner, "main"));
        } finally {
            redis.connection().setAutoFlushCommands(true);
            redis.connection().flushCommands();
        }
    }

    @Test
    void firstJoinClaimsAndOtherServerIsBusy() {
        UUID player = UUID.randomUUID();
        assertEquals(ClaimResult.CLAIMED, locks.claim(player, "main-1"));
        assertEquals(ClaimResult.CLAIMED, locks.claim(player, "main-1"));
        assertEquals(ClaimResult.BUSY, locks.claim(player, "main-2"));
        assertEquals(0L, locks.handoffSecondsLeft(player));
        assertTrue(locks.release(player, "main-1"));
        assertEquals(0L, locks.handoffSecondsLeft(player));
        assertEquals(ClaimResult.CLAIMED, locks.claim(player, "main-2"));
    }

    @Test
    void handoffMovesOwnershipOnlyToTarget() {
        UUID player = UUID.randomUUID();
        locks.claim(player, "main-1");
        assertFalse(locks.beginHandoff(player, "main-2", "inst-1", "req-1"));
        assertTrue(locks.beginHandoff(player, "main-1", "inst-1", "req-1"));
        long remaining = locks.handoffSecondsLeft(player);
        assertTrue(remaining > 0 && remaining <= SessionLocks.TTL.toSeconds());
        assertEquals(Optional.of(new LockState.Handoff("inst-1", "req-1")), locks.inspect(player));

        // The source server's quit handling must not delete a handed-off lock as an owned release
        assertFalse(locks.release(player, "main-1"));
        assertEquals(ClaimResult.BUSY, locks.claim(player, "inst-2"));
        assertEquals(ClaimResult.HANDOFF_CLAIMED, locks.claim(player, "inst-1"));
        assertEquals(Optional.of(new LockState.Owned("inst-1")), locks.inspect(player));
        // Cannot revert after the destination server has taken it
        assertFalse(locks.abortHandoff(player, "main-1", "req-1"));
    }

    @Test
    void abortRestoresOwnershipToOrigin() {
        UUID player = UUID.randomUUID();
        locks.claim(player, "main-1");
        assertTrue(locks.beginHandoff(player, "main-1", "inst-1", "req-2"));
        assertFalse(locks.abortHandoff(player, "main-1", "req-other"));
        assertTrue(locks.abortHandoff(player, "main-1", "req-2"));
        assertEquals(Optional.of(new LockState.Owned("main-1")), locks.inspect(player));
    }

    @Test
    void disconnectDuringHandoffReleasesOnlyThatRequest() {
        UUID player = UUID.randomUUID();
        locks.claim(player, "main-1");
        locks.beginHandoff(player, "main-1", "inst-1", "req-3");
        assertFalse(locks.releaseHandoff(player, "req-other"));
        assertTrue(locks.releaseHandoff(player, "req-3"));
        assertTrue(locks.inspect(player).isEmpty());
    }

    @Test
    void awaitClaimWaitsForHandoff() throws Exception {
        UUID player = UUID.randomUUID();
        locks.claim(player, "main-1");
        CompletableFuture<ClaimResult> target =
                CompletableFuture.supplyAsync(
                        () -> locks.awaitClaim(player, "inst-1", SessionLocks.HANDOFF_WAIT));
        Thread.sleep(500);
        assertTrue(locks.beginHandoff(player, "main-1", "inst-1", "req-4"));
        assertEquals(ClaimResult.HANDOFF_CLAIMED, target.get(5, TimeUnit.SECONDS));
    }

    @Test
    void refreshExtendsOnlyOwnLocks() {
        UUID mine = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        locks.claim(mine, "main-1");
        locks.claim(other, "main-2");
        assertEquals(1, locks.refresh(List.of(mine, other), "main-1"));
    }

    @Test
    void delayedRefreshNeverReclaimsReleasedTransferredOrExpiredKeys() {
        UUID own = UUID.randomUUID();
        UUID away = UUID.randomUUID();
        UUID moving = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        UUID expired = UUID.randomUUID();
        var snapshot = List.of(own, away, moving, gone, expired);
        for (UUID player : snapshot) {
            assertEquals(ClaimResult.CLAIMED, locks.claim(player, "main"));
        }
        assertTrue(locks.beginHandoff(away, "main", "lobby", "taken"));
        assertEquals(ClaimResult.HANDOFF_CLAIMED, locks.claim(away, "lobby"));
        assertTrue(locks.beginHandoff(moving, "main", "lobby", "pending"));
        assertTrue(locks.release(gone, "main"));
        assertTrue(redis.sessions().pexpire(SessionLocks.key(expired), 0));
        for (UUID player : List.of(own, away, moving)) {
            assertTrue(redis.sessions().pexpire(SessionLocks.key(player), 10_000));
        }
        assertEquals(1, locks.refresh(snapshot, "main"));
        assertTrue(redis.sessions().pttl(SessionLocks.key(own)) > 10_000);
        assertTrue(redis.sessions().pttl(SessionLocks.key(away)) <= 10_000);
        assertTrue(redis.sessions().pttl(SessionLocks.key(moving)) <= 10_000);
        assertEquals(Optional.of(new LockState.Owned("lobby")), locks.inspect(away));
        assertEquals(Optional.of(new LockState.Handoff("lobby", "pending")), locks.inspect(moving));
        assertTrue(locks.inspect(gone).isEmpty());
        assertTrue(locks.inspect(expired).isEmpty());
    }

    @Test
    void distributedLockIsExclusive() {
        DistributedLock lock = new DistributedLock(redis);
        var first = lock.tryAcquire("harbor:test:lock", Duration.ofSeconds(5));
        assertTrue(first.isPresent());
        assertTrue(lock.tryAcquire("harbor:test:lock", Duration.ofSeconds(5)).isEmpty());
        assertTrue(first.get().release());
        assertTrue(lock.tryAcquire("harbor:test:lock", Duration.ofSeconds(5)).isPresent());
    }
}
