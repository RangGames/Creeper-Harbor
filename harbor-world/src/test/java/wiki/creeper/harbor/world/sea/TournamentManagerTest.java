package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.world.api.ActiveSeaEvent;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.content.SeaEventDef;

class TournamentManagerTest {
    private static final Instant START = Instant.parse("2026-12-26T11:00:00Z");
    private static final Instant END = START.plusSeconds(3600);
    private static final RegionId BAY = RegionId.parse("region/harbor");
    private static final RegionId CORAL = RegionId.parse("region/coral_isles");
    private static final ActiveSeaEvent RUN =
            new ActiveSeaEvent(
                    "weekly_tournament_202612262000",
                    HarborId.parse("event/weekly_tournament"),
                    "주간 낚시 대회",
                    SeaEventType.TOURNAMENT,
                    null,
                    null,
                    START,
                    END,
                    ActiveSeaEvent.Phase.ACTIVE,
                    1,
                    List.of());

    @Test
    void startIsInclusiveAndEndIsExclusiveEvenBeforeSchedulerCleanup() {
        assertFalse(TournamentManager.eligible(RUN, CatchSource.ROD, BAY, START.minusNanos(1)));
        assertTrue(TournamentManager.eligible(RUN, CatchSource.ROD, BAY, START));
        assertTrue(TournamentManager.eligible(RUN, CatchSource.ROD, BAY, END.minusNanos(1)));
        assertFalse(TournamentManager.eligible(RUN, CatchSource.ROD, BAY, END));
        assertFalse(TournamentManager.eligible(RUN, CatchSource.ROD, BAY, END.plusNanos(1)));
        assertFalse(
                TournamentManager.eligible(
                        RUN.withPhase(ActiveSeaEvent.Phase.WARN), CatchSource.ROD, BAY, START));
    }

    @Test
    void globalTournamentAcceptsOnlyRodCatchesInAnyWaters() {
        for (RegionId region : List.of(BAY, CORAL)) {
            assertTrue(TournamentManager.eligible(RUN, CatchSource.ROD, region, START));
            assertFalse(TournamentManager.eligible(RUN, CatchSource.TRAP, region, START));
            assertFalse(TournamentManager.eligible(RUN, CatchSource.BOSS, region, START));
        }
        ActiveSeaEvent local =
                new ActiveSeaEvent(
                        RUN.runId(),
                        RUN.eventId(),
                        RUN.name(),
                        RUN.type(),
                        BAY,
                        null,
                        START,
                        END,
                        RUN.phase(),
                        1,
                        List.of());
        assertTrue(TournamentManager.eligible(local, CatchSource.ROD, BAY, START));
        assertFalse(TournamentManager.eligible(local, CatchSource.ROD, CORAL, START));
    }

    @Test
    void scoreUsesGradeAndRoundsQualityOnlyOnce() {
        var cfg =
                new SeaEventDef.Tournament(
                        Map.of(Grade.RARE, 10, Grade.MYTHIC, 500), 0.25, "tournament", List.of());
        assertEquals(10, TournamentManager.score(cfg, Grade.RARE, 1));
        assertEquals(13, TournamentManager.score(cfg, Grade.RARE, 2));
        assertEquals(15, TournamentManager.score(cfg, Grade.RARE, 3));
        assertEquals(1000, TournamentManager.score(cfg, Grade.MYTHIC, 5));
        assertEquals(0, TournamentManager.score(cfg, Grade.COMMON, 5));
    }

    @Test
    void onlyCommittedOrPreviouslyPaidLedgerEntriesCountAsCredit() {
        assertTrue(TournamentManager.credited(Result.ok(5000L)));
        for (LedgerError error : LedgerError.values()) {
            assertEquals(
                    error == LedgerError.DUPLICATE,
                    TournamentManager.credited(Result.err(error)));
        }
    }

    @Test
    void pointsAreAnnouncedOnMainOnlyAfterTheCommitAndNeverOnFailureOrClose() {
        var main = new ArrayList<Runnable>();
        var notices = new ArrayList<String>();
        var errors = new ArrayList<Throwable>();
        var accepted = new CompletableFuture<Boolean>();
        var failed = new CompletableFuture<Boolean>();
        var closed = new CompletableFuture<Boolean>();
        for (var save : List.of(accepted, failed, closed)) {
            var _ = TournamentManager.announce(save, main::add, notices::add, errors::add);
        }
        assertTrue(main.isEmpty());
        assertTrue(notices.isEmpty());
        var error = new IllegalStateException("forced rollback");
        failed.completeExceptionally(error);
        closed.complete(false);
        accepted.complete(true);
        assertTrue(notices.isEmpty());
        main.forEach(Runnable::run);
        assertEquals(List.of(error), errors);
        assertEquals(
                List.of(
                        "world.tournament.save_failed",
                        "world.tournament.closed",
                        "world.tournament.points"),
                notices);
    }
}
