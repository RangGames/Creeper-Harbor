package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossService.StartResult;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.logic.GlyphSequence;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

class DungeonRunTest {
    private static final UUID LEADER = new UUID(0, 1);
    private static final UUID PARTNER = new UUID(0, 2);

    private static DungeonRun run() {
        DungeonDef def =
                new DungeonDef(
                        HarborId.parse("dungeon/test"),
                        "test",
                        RegionId.parse("region/test"),
                        "test",
                        null,
                        1,
                        4,
                        2,
                        2400,
                        3,
                        List.of(),
                        List.of(),
                        List.of(),
                        new DungeonDef.Loot(0, 0, List.of(), List.of()),
                        List.of(),
                        List.of(),
                        0);
        return new DungeonRun(
                UUID.randomUUID(), def, 0, null, List.of(), List.of(), List.of(), 123, LEADER);
    }

    @Test
    void losingTheOnlyRodHasOneBoundedRejoinWindowPerEncounter() {
        DungeonRun run = run();
        assertFalse(run.waitingForRod());
        assertEquals(60, run.rodWaitSeconds(1000, 60));
        assertTrue(run.waitingForRod());
        assertEquals(55, run.rodWaitSeconds(6000, 60));
        assertEquals(1, run.rodWaitSeconds(60999, 60));
        assertEquals(0, run.rodWaitSeconds(61000, 60));
        assertEquals(0, run.rodWaitSeconds(71000, 60));
        run.bossRetry = 5;
        run.resetBossWait();
        assertFalse(run.waitingForRod());
        assertEquals(0, run.bossRetry);
        assertEquals(12, run.rodWaitSeconds(72000, 12));
        assertEquals(0, run.rodWaitSeconds(84000, 12));
        run.resetObjective();
        assertFalse(run.waitingForRod());
    }

    @Test
    void rejoinDeadlineAppliesEvenBetweenServerTicks() {
        var member =
                new DungeonRun.Member(
                        LEADER, new DungeonRepository.ReturnPoint("test", 0, 0, 0, 0, 0), "", 0);
        member.online = false;
        member.offlineUntil = 100;
        assertFalse(member.expired(99));
        assertTrue(member.expired(100));
        member.online = true;
        assertFalse(member.expired(101));
    }

    @Test
    void replayKeepsCorrectGlyphsAndOldFlashesCannotRunAfterExit() {
        DungeonRun run = run();
        var sequence = new GlyphSequence(List.of(1, 2, 1));
        run.glyphs = sequence;
        sequence.press(1);
        int token = run.showToken;
        run.replayGlyphs();
        assertEquals(1, sequence.progress());
        assertNotEquals(token, run.showToken);
        assertEquals(2, run.retryIn);
        int replay = run.showToken;
        run.cancelGlyphs();
        assertNotEquals(replay, run.showToken);
        assertNull(run.glyphs);
        assertEquals(0, run.retryIn);
    }

    @Test
    void memberCanClaimPreviousBonusOnceAfterFinalChestSpawns() {
        DungeonRun run = run();
        Location vault = new Location(null, 2, 3, 4);
        Location finale = new Location(null, 12, 3, 4);
        run.chest = vault;
        run.bonusChests.put(vault, 0.4);
        run.resetObjective();
        assertNull(run.chest);
        run.chest = finale;
        assertEquals(0.4, run.claimBonus(vault.clone()));
        assertNull(run.claimBonus(vault));
        assertNull(run.claimBonus(finale));
        assertEquals(0.4, run.bonus);
        assertEquals(finale, run.chest);
    }

    @Test
    void eliteSummonsUseTheLivingLimit() {
        DungeonRun run = run();
        run.elite = LEADER;
        run.mobs.add(LEADER);
        run.mobs.add(PARTNER);
        assertEquals(1, run.livingAdds());
        run.mobs.remove(PARTNER);
        assertEquals(0, run.livingAdds());
    }

    @Test
    void transientBossFailuresAreRetriedAndInvalidDefinitionsAreNot() {
        assertTrue(DungeonBosses.retryable(StartResult.NO_SLOT));
        assertTrue(DungeonBosses.retryable(StartResult.BUSY));
        assertFalse(DungeonBosses.retryable(StartResult.WRONG_SERVER));
        assertFalse(DungeonBosses.retryable(StartResult.UNKNOWN_BOSS));
        assertFalse(DungeonBosses.retryable(StartResult.CANCELLED));
    }

    @Test
    void partyQuotaFailureRollsBackOtherMembersInTheSameTransaction() throws SQLException {
        var used = new ArrayList<UUID>();
        var savepoint =
                (Savepoint)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Savepoint.class},
                                (proxy, method, args) -> {
                                    throw new UnsupportedOperationException();
                                });
        var connection =
                (Connection)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "setSavepoint" -> savepoint;
                                            case "rollback" -> {
                                                assertSame(savepoint, args[0]);
                                                assertEquals(List.of(LEADER), used);
                                                used.clear();
                                                yield null;
                                            }
                                            default -> throw new UnsupportedOperationException();
                                        });
        var limits =
                (WeeklyLimitService)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {WeeklyLimitService.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "tryConsume" -> {
                                                assertSame(connection, args[0]);
                                                UUID uuid = (UUID) args[1];
                                                yield !uuid.equals(PARTNER) && used.add(uuid);
                                            }
                                            case "currentWeek" -> 7;
                                            default -> throw new UnsupportedOperationException();
                                        });
        assertEquals(
                List.of(PARTNER),
                DungeonEntry.consume(connection, limits, List.of(PARTNER, LEADER), "d", 7, 2));
        assertTrue(used.isEmpty());
        assertTrue(DungeonEntry.consume(connection, limits, List.of(LEADER), "d", 7, 2).isEmpty());
        assertEquals(List.of(LEADER), used);
        assertThrows(
                SQLException.class,
                () -> DungeonEntry.consume(connection, limits, List.of(LEADER), "d", 6, 2));
    }
}
