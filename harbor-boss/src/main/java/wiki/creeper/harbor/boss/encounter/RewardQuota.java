package wiki.creeper.harbor.boss.encounter;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.season.api.LimitResult;
import wiki.creeper.harbor.season.api.SeasonServices;

/** Retry only the read. Neither spending nor refunding the weekly quota is idempotent. */
final class RewardQuota {
    private RewardQuota() {}

    static void withPity(
            Encounter encounter,
            UUID player,
            String key,
            LimitResult limit,
            Consumer<Map<String, Integer>> grant) {
        var mgr = encounter.mgr;
        int season = SeasonServices.clock().current().value();
        var _ =
                readPity(
                                () ->
                                        mgr.api()
                                                .database()
                                                .async(
                                                        con ->
                                                                BossRepository.pity(
                                                                        con,
                                                                        player,
                                                                        season,
                                                                        encounter.def.id())),
                                task -> {
                                    var _ = mgr.tasks().later(20, task);
                                })
                        .whenCompleteAsync(
                                (pity, error) -> {
                                    if (error != null) {
                                        mgr.log()
                                                .warn(
                                                        "보스 천장 조회 실패 · 보상 보류 {} {}",
                                                        encounter.id,
                                                        player,
                                                        error);
                                        refund(mgr, player, key, limit);
                                        return;
                                    }
                                    grant.accept(pity);
                                },
                                mgr.tasks().main());
    }

    static void refund(EncounterManager mgr, UUID player, String key, LimitResult limit) {
        if (!limit.consumed()) return;
        var _ =
                refund(limit, week -> SeasonServices.limits().refund(player, key, week))
                        .whenComplete(
                                (ok, error) -> {
                                    if (error != null || !Boolean.TRUE.equals(ok)) {
                                        mgr.log()
                                                .warn(
                                                        "보스 주간 횟수 환급 실패 {} {} {}주",
                                                        player,
                                                        key,
                                                        limit.week(),
                                                        error);
                                    }
                                });
    }

    static CompletableFuture<Map<String, Integer>> readPity(
            Supplier<CompletableFuture<Map<String, Integer>>> read, Executor delayed) {
        return readPity(read, delayed, 2);
    }

    private static CompletableFuture<Map<String, Integer>> readPity(
            Supplier<CompletableFuture<Map<String, Integer>>> read, Executor delayed, int retries) {
        CompletableFuture<Map<String, Integer>> attempt;
        try {
            // Only a successful query returning an empty map means no counters yet.
            attempt = read.get().thenApply(Objects::requireNonNull);
        } catch (RuntimeException error) {
            attempt = CompletableFuture.failedFuture(error);
        }
        if (retries == 0) return attempt;
        return attempt.exceptionallyComposeAsync(
                error -> readPity(read, delayed, retries - 1), delayed);
    }

    static CompletableFuture<Boolean> refund(
            LimitResult result, IntFunction<CompletableFuture<Boolean>> restore) {
        if (!result.consumed()) return CompletableFuture.completedFuture(false);
        // Completion may be in the following week. Never decrement the current counter implicitly.
        return restore.apply(result.week());
    }
}
