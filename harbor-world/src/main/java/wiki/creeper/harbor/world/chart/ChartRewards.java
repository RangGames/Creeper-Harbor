package wiki.creeper.harbor.world.chart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.event.ChartProgressEvent;
import wiki.creeper.harbor.world.region.WorldIndex;

/** Main-thread claim decisions. A visited bit and a committed reward are independent. */
final class ChartRewards {
    private record Claim(UUID player, String ref) {}

    private record Credit(String ref, Currency currency) {}

    private final WorldKit kit;
    private final ChartManager charts;
    private final Set<Claim> pending = new HashSet<>();
    private final Set<UUID> retrying = new HashSet<>();

    ChartRewards(WorldKit kit, ChartManager charts) {
        this.kit = kit;
        this.charts = charts;
    }

    void claim(Player player, WorldIndex.Entry region) {
        inspect(player, region, null);
    }

    /**
     * Old servers marked the step before writing two independent credits. Repair only missing ones.
     */
    void reconcile(Player player) {
        UUID uuid = player.getUniqueId();
        int season = kit.season();
        if (!active(player, season)) return;
        if (kit.index().regions().stream()
                .noneMatch(
                        e -> {
                            ChartBits bits = charts.bits(uuid, e);
                            return bits.claimed() != 0 || bits.visited() > 0;
                        })) return;
        var _ =
                kit.api()
                        .database()
                        .async(
                                c -> {
                                    Set<Credit> paid = new HashSet<>();
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT ref_id, currency FROM ledger WHERE uuid = ? "
                                                            + "AND reason = 'CHART_REWARD' AND ref_id LIKE ? AND delta > 0")) {
                                        ps.setString(1, uuid.toString());
                                        ps.setString(2, "chart:s" + season + ":%");
                                        try (var rs = ps.executeQuery()) {
                                            while (rs.next())
                                                paid.add(
                                                        new Credit(
                                                                rs.getString(1),
                                                                Currency.valueOf(rs.getString(2))));
                                        }
                                    }
                                    return paid;
                                })
                        .whenCompleteAsync(
                                (paid, error) -> {
                                    if (!active(player, season)) return;
                                    if (error != null) {
                                        kit.log().warn("해도 지급 내역을 확인할 수 없습니다 {}", uuid, error);
                                        retry(player);
                                        return;
                                    }
                                    for (var entry : kit.index().regions())
                                        inspect(player, entry, paid);
                                },
                                kit.tasks().main());
    }

    private boolean active(Player player, int season) {
        return player.isOnline()
                && kit.season() == season
                && !kit.api().players().frozen(player.getUniqueId())
                && kit.api().players().get(player.getUniqueId()).isPresent();
    }

    private void retry(Player player) {
        UUID uuid = player.getUniqueId();
        if (!retrying.add(uuid)) return;
        var _ =
                kit.tasks()
                        .later(
                                200,
                                () -> {
                                    retrying.remove(uuid);
                                    reconcile(player);
                                });
    }

    private void inspect(Player player, WorldIndex.Entry region, @Nullable Set<Credit> paid) {
        var b = kit.balance();
        UUID id = player.getUniqueId();
        var before = charts.bits(id, region);
        double ratio = before.ratio(region.mask());
        int season = kit.season();
        for (int step = 1; step <= b.chartSteps(); step++) {
            boolean claimed = before.isClaimed(step);
            if (claimed ? paid == null : ratio < b.chartStep(step)) continue;
            String ref = "chart:s" + season + ":" + region.id().id().name() + ":" + step;
            var key = new Claim(id, ref);
            if (pending.contains(key) || !active(player, season)) continue;
            long gold =
                    Math.round(
                            region.ext().hourlyGold()
                                    * b.chartStepGoldRatio()
                                    * (1 + kit.stat(player, "chart_reward_gold", 0)));
            int scales = step == b.chartSteps() ? b.chartCompleteMulbineul() : 0;
            if (paid != null) {
                if (paid.contains(new Credit(ref, Currency.GOLD))) gold = 0;
                if (paid.contains(new Credit(ref, Currency.MULBINEUL))) scales = 0;
            }
            if (gold <= 0 && scales <= 0) {
                if (!claimed) mark(player, region, step);
                continue;
            }
            pay(player, region, season, step, key, gold, scales);
        }
    }

    private void pay(
            Player player,
            WorldIndex.Entry region,
            int season,
            int step,
            Claim key,
            long gold,
            int scales) {
        var awards = new ArrayList<LedgerEntry>();
        if (gold > 0)
            awards.add(
                    new LedgerEntry(
                            key.player(),
                            Currency.GOLD,
                            gold,
                            LedgerReason.CHART_REWARD,
                            key.ref()));
        if (scales > 0)
            awards.add(
                    new LedgerEntry(
                            key.player(),
                            Currency.MULBINEUL,
                            scales,
                            LedgerReason.CHART_REWARD,
                            key.ref()));
        pending.add(key);
        try {
            var payment = kit.api().currency().atomic(awards, null);
            kit.api().players().holdSession(key.player(), payment);
            var _ =
                    payment.whenCompleteAsync(
                            (result, error) -> {
                                pending.remove(key);
                                if (!active(player, season)) return;
                                if (error != null || !result.isOk()) {
                                    if (!(result instanceof Result.Err<?, ?> err
                                            && err.error() == LedgerError.DUPLICATE))
                                        kit.log()
                                                .warn(
                                                        "해도 보상 지급 재시도 {} {}",
                                                        key.ref(),
                                                        result,
                                                        error);
                                    // A duplicate may mean that only ONE legacy currency was paid.
                                    retry(player);
                                    return;
                                }
                                boolean first = mark(player, region, step);
                                var b = kit.balance();
                                kit.send(
                                        player,
                                        step == b.chartSteps()
                                                ? "world.chart.complete"
                                                : "world.chart.step",
                                        Placeholder.parsed("name", region.def().name()),
                                        Placeholder.unparsed(
                                                "percent",
                                                String.valueOf(
                                                        Math.round(b.chartStep(step) * 100))),
                                        Placeholder.unparsed("reward", String.valueOf(gold)),
                                        Placeholder.unparsed("mulbineul", String.valueOf(scales)));
                                if (first)
                                    Bukkit.getPluginManager()
                                            .callEvent(
                                                    new ChartProgressEvent(
                                                            player,
                                                            region.id(),
                                                            charts.bits(key.player(), region)
                                                                            .ratio(region.mask())
                                                                    * 100,
                                                            step));
                            },
                            kit.tasks().main());
        } catch (RuntimeException failure) {
            pending.remove(key);
            kit.log().warn("해도 지급 요청 실패 {}", key.ref(), failure);
            retry(player);
        }
    }

    private boolean mark(Player player, WorldIndex.Entry region, int step) {
        var latest = charts.bits(player.getUniqueId(), region);
        if (latest.isClaimed(step)) return false;
        charts.store(player, region, latest.withClaimed(latest.claimed() | (1 << (step - 1))));
        return true;
    }
}
