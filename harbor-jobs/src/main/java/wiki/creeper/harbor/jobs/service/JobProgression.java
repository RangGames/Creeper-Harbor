package wiki.creeper.harbor.jobs.service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.jobs.api.ExpGrant;
import wiki.creeper.harbor.jobs.api.ExpSource;
import wiki.creeper.harbor.jobs.api.event.JobExpGainEvent;
import wiki.creeper.harbor.jobs.api.event.JobLevelUpEvent;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.data.JobsData;

/** Experience, tier caps and idempotent milestone rewards. */
final class JobProgression {
    private final java.util.Set<String> claiming = new java.util.HashSet<>();
    private final JobsManager jobs;
    private final HarborApi api;
    private final JobAdvancement advancement;

    JobProgression(JobsManager jobs, HarborApi api, JobAdvancement advancement) {
        this.jobs = jobs;
        this.api = api;
        this.advancement = advancement;
    }

    // ------------------------------------------------------------------ Experience

    public long grantExp(UUID player, ExpGrant grant) {
        Optional<HarborPlayer> found = api.players().get(player);
        if (found.isEmpty() || grant.base() <= 0) {
            return 0;
        }
        HarborPlayer hp = found.get();
        JobsBalance b = jobs.balance();
        double amount = grant.base();
        // Region decay: ×mult at recommended level + gap or above (gold and quality untouched)
        if (grant.source() == ExpSource.FISHING && grant.region() != null) {
            Optional<RegionDef> region = jobs.content().get(RegionDef.TYPE, grant.region().id());
            if (region.isPresent()
                    && region.get().recLevel() > 0
                    && hp.level() >= region.get().recLevel() + b.regionDecayGap()) {
                amount *= b.regionDecayMult();
            }
        }
        amount *= api.modifiers().value(player, JobsManager.EXP_GAIN);
        if (grant.source() == ExpSource.FISHING)
            amount *=
                    api.modifiers()
                            .apply(
                                    player,
                                    wiki.creeper.harbor.core.api.StatKey.of("fleet_fishing_exp"),
                                    1.0);
        JobExpGainEvent event = new JobExpGainEvent(player, grant.source(), amount);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return 0;
        }
        long granted = Math.max(0L, (long) Math.floor(event.amount()));
        addExp(hp, granted, grant.source() == ExpSource.QUEST);
        return granted;
    }

    /**
     * Adds EXP and levels up to the per-tier level cap. EXP beyond the cap is kept in overflow, up
     * to one more level's worth.
     */
    public void addExp(HarborPlayer hp, long amount) {
        addExp(hp, amount, false);
    }

    private void addExp(HarborPlayer hp, long amount, boolean questReward) {
        if (amount <= 0) {
            return;
        }
        int before = hp.level();
        JobsData data = jobs.data(hp);
        Progress next =
                advance(
                        jobs.curve(),
                        before,
                        hp.exp(),
                        data.overflowExp(),
                        amount,
                        jobs.levelCap(hp.jobTier()));
        if (next.overflow() != data.overflowExp()) {
            hp.set(JobsManager.COMPONENT, data.withOverflow(next.overflow()));
        }
        hp.setJob(hp.jobLine().orElse(null), hp.jobTier(), next.level(), next.exp());
        for (int reached = before + 1; reached <= next.level(); reached++) {
            onLevelUp(hp, reached);
        }
        if (next.level() > before) announce(hp, before, next, questReward);
    }

    static boolean firstGuide(int before, boolean shown) {
        return before == 1 && !shown;
    }

    private void announce(HarborPlayer hp, int before, Progress next, boolean questReward) {
        Player player = Bukkit.getPlayer(hp.uuid());
        if (player == null) return;
        int gained = next.level() - before;
        var title =
                api.messages()
                        .get(
                                gained > 1 ? "jobs.level_up.range" : "jobs.level_up.title",
                                Placeholder.unparsed("before", String.valueOf(before)),
                                Placeholder.unparsed("level", String.valueOf(next.level())));
        var subtitle =
                api.messages()
                        .get(
                                "jobs.level_up.subtitle",
                                Placeholder.unparsed("amount", String.valueOf(gained)));
        player.sendMessage(title.appendSpace().append(subtitle));
        var flags = api.flags();
        String flag = "jobs/scale_guide";
        if (firstGuide(before, flags.hasPlayer(hp.uuid(), flag))) {
            api.messages().send(player, "jobs.level_up.guide");
            var _ = flags.setPlayer(hp.uuid(), FlagService.Scope.PERM, flag);
        }
        if (next.celebrate(next.level(), questReward)) {
            api.ui()
                    .title(
                            player,
                            title,
                            subtitle,
                            Duration.ofMillis(250),
                            Duration.ofSeconds(2),
                            Duration.ofMillis(500));
            HarborSounds.play(player, "harbor:ui.level_up");
            advancement.levelUpBurst(player);
        }
    }

    record Progress(int level, long exp, long overflow) {
        boolean celebrate(int reached, boolean questReward) {
            return !questReward && reached == level;
        }
    }

    static Progress advance(
            LevelCurve curve, int level, long exp, long overflow, long amount, int cap) {
        long remaining = exp + Math.min(Long.MAX_VALUE - exp, amount);
        while (level < cap && remaining >= curve.need(level)) {
            remaining -= curve.need(level++);
        }
        if (level < cap) return new Progress(level, remaining, overflow);
        long limit = curve.need(level);
        return new Progress(
                level, 0, Math.min(limit, Math.min(limit, overflow) + Math.min(limit, remaining)));
    }

    private void onLevelUp(HarborPlayer hp, int level) {
        Bukkit.getPluginManager().callEvent(new JobLevelUpEvent(hp.uuid(), level));
        // The reference ID is unique, so even if the level is rewound the same level reward is not
        // granted again
        String ref = "lvl:" + hp.season().value() + ":" + hp.uuid() + ":" + level;
        var _ = api.currency().give(hp.uuid(), Currency.MULBINEUL, 1, LedgerReason.LEVEL_UP, ref);
        jobs.updateCatchup(hp.uuid());
        Player player = Bukkit.getPlayer(hp.uuid());
        if (player != null
                && level == jobs.levelCap(hp.jobTier())
                && hp.jobTier() != JobTier.THIRD) {
            api.messages().send(player, "jobs.advance.hint");
        }
    }

    public boolean claimTierFirstQuality(UUID player, Quality quality) {
        Optional<HarborPlayer> found = api.players().get(player);
        if (found.isEmpty()) {
            return false;
        }
        HarborPlayer hp = found.get();
        JobsData data = jobs.data(hp);
        boolean eligible =
                (hp.jobTier() == JobTier.SECOND && quality.stars() == 4 && !data.tierFirstQ4())
                        || (hp.jobTier() == JobTier.THIRD
                                && quality.stars() == 5
                                && !data.tierFirstQ5());
        if (!eligible) {
            return false;
        }
        var key = "tfq:" + hp.season().value() + ":" + player + ":" + quality.stars();
        if (!claiming.add(key)) return false;

        var _ =
                api.currency()
                        .give(
                                player,
                                Currency.MULBINEUL,
                                jobs.balance().tierFirstQualityBonus(),
                                LedgerReason.TIER_FIRST_QUALITY,
                                key)
                        .whenCompleteAsync(
                                (r, error) -> {
                                    claiming.remove(key);
                                    if (error != null
                                            || (r
                                                            instanceof
                                                            Result.Err<Long, LedgerError>(
                                                                    LedgerError code)
                                                    && code != LedgerError.DUPLICATE)) {
                                        jobs.log().warn("첫 품질 물비늘 지급 실패: {}", key, error);
                                        return;
                                    }
                                    if (hp.equals(api.players().get(player).orElse(null))) {
                                        hp.set(
                                                JobsManager.COMPONENT,
                                                jobs.data(hp).withTierFirst(quality.stars()));
                                    }
                                },
                                jobs.tasks().main());
        return true;
    }
}
