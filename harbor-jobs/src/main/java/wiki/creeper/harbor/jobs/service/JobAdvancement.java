package wiki.creeper.harbor.jobs.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.task.Sequence;
import wiki.creeper.harbor.jobs.api.AdvanceResult;
import wiki.creeper.harbor.jobs.api.event.JobAdvanceCheckEvent;
import wiki.creeper.harbor.jobs.api.event.JobAdvancedEvent;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.data.JobsRepository;

/**
 * Job advancement flow (docs 20 2.4): line choice and confirmation dialogs, the gold payment
 * transaction, and the post-commit cache, passives, overflow, event and cutscene. Main thread only.
 */
final class JobAdvancement {

    /** Who else sees the advancement burst (blocks). */
    private static final double BURST_VIEW = 32;

    /** Advancement burst color. */
    private static final int GOLD = 0xFFE6A8;

    /** Low intensity blue for the ground ring, including in first person. */
    private static final int LEVEL_RING = 0x307890;

    private static final Duration DIALOG_TIMEOUT = Duration.ofMinutes(5);

    private final JobsManager m;
    private final Map<UUID, CompletableFuture<AdvanceResult>> pending = new HashMap<>();

    void cancel(UUID uuid) {
        var request = pending.remove(uuid);
        if (request != null) request.complete(AdvanceResult.CANCELLED);
    }

    void stop() {
        List.copyOf(pending.keySet()).forEach(this::cancel);
    }

    JobAdvancement(JobsManager m) {
        this.m = m;
    }

    CompletableFuture<AdvanceResult> request(Player player, JobTier target) {
        HarborPlayer hp = m.api().players().get(player);
        JobsBalance b = m.balance();
        if (m.busy().contains(hp.uuid()) || m.api().players().frozen(hp.uuid())) {
            return CompletableFuture.completedFuture(AdvanceResult.BUSY);
        }
        if (target.level() != hp.jobTier().level() + 1) {
            return CompletableFuture.completedFuture(AdvanceResult.WRONG_TIER);
        }
        if (hp.level() < b.advanceLevel(target)) {
            return CompletableFuture.completedFuture(AdvanceResult.LEVEL_TOO_LOW);
        }
        long cost = b.advanceCost(target);
        if (hp.balance(Currency.GOLD) < cost) {
            return CompletableFuture.completedFuture(AdvanceResult.NOT_ENOUGH_GOLD);
        }
        CompletableFuture<AdvanceResult> result = new CompletableFuture<>();
        UUID uuid = hp.uuid();
        cancel(uuid);
        pending.put(uuid, result);
        var _ = result.whenComplete((v, e) -> pending.remove(uuid, result));
        var _ =
                m.tasks()
                        .later(
                                DIALOG_TIMEOUT.toSeconds() * 20,
                                () -> {
                                    if (pending.remove(uuid, result)) {
                                        result.complete(AdvanceResult.CANCELLED);
                                        if (target == JobTier.SECOND && player.isOnline())
                                            m.selectScreen().closeOpen(player);
                                    }
                                });
        if (target == JobTier.SECOND) {
            // The line is picked on the job selection screen (character preview, previous / next
            // / confirm); the cost confirmation dialog still follows
            m.selectScreen()
                    .open(
                            player,
                            List.of(JobLine.values()),
                            line -> confirmAdvance(player, target, line, cost, result),
                            () -> result.complete(AdvanceResult.CANCELLED));
        } else {
            hp.jobLine()
                    .ifPresentOrElse(
                            line -> confirmAdvance(player, target, line, cost, result),
                            () -> result.complete(AdvanceResult.FAILED));
        }
        return result;
    }

    private void confirmAdvance(
            Player player,
            JobTier target,
            JobLine line,
            long cost,
            CompletableFuture<AdvanceResult> result) {
        if (result.isDone()) return;
        String name =
                m.lineDef(line)
                        .map(d -> d.name(target.level()))
                        .orElseGet(
                                () ->
                                        m.api()
                                                .messages()
                                                .plainText("display_fallback." + line.key()));
        m.api()
                .dialogs()
                .confirm(
                        player,
                        m.api().messages().get("jobs.advance.confirm_title"),
                        List.of(
                                m.api()
                                        .messages()
                                        .get(
                                                "jobs.advance.confirm_body",
                                                Placeholder.unparsed("job", name),
                                                Placeholder.unparsed(
                                                        "cost", String.valueOf(cost)))),
                        m.api().messages().get("jobs.advance.yes"),
                        m.api().messages().get("jobs.advance.no"),
                        ok -> {
                            if (!ok) {
                                result.complete(AdvanceResult.CANCELLED);
                                return;
                            }
                            commitAdvance(player, target, line, cost, result);
                        });
    }

    private void commitAdvance(
            Player player,
            JobTier target,
            JobLine line,
            long cost,
            CompletableFuture<AdvanceResult> result) {
        UUID uuid = player.getUniqueId();
        if (result.isDone() || !pending.remove(uuid, result)) return;
        HarborPlayer hp = m.api().players().get(uuid).orElse(null);
        if (!player.isOnline() || hp == null || m.api().players().frozen(uuid)) {
            result.complete(AdvanceResult.CANCELLED);
            return;
        }
        JobsBalance balance = m.balance();
        if (target.level() != hp.jobTier().level() + 1
                || (target == JobTier.THIRD && hp.jobLine().orElse(null) != line)
                || m.lineDef(line).isEmpty()) {
            result.complete(AdvanceResult.WRONG_TIER);
            return;
        }
        if (hp.level() < balance.advanceLevel(target)) {
            result.complete(AdvanceResult.LEVEL_TOO_LOW);
            return;
        }
        if (hp.balance(Currency.GOLD) < cost) {
            result.complete(AdvanceResult.NOT_ENOUGH_GOLD);
            return;
        }
        JobAdvanceCheckEvent check = new JobAdvanceCheckEvent(uuid, target, line);
        if (cost != balance.advanceCost(target) || !check.callEvent()) {
            result.complete(AdvanceResult.CANCELLED);
            return;
        }
        if (!m.busy().add(uuid)) {
            result.complete(AdvanceResult.BUSY);
            return;
        }
        // Reserve only after the final confirmation. An absent exam provider must never
        // allow a charge, including on servers where Quest is not installed.
        JobAdvanceCheckEvent.Submission submission;
        try {
            submission = check.prepareExam().orElse(null);
        } catch (RuntimeException ex) {
            m.busy().remove(uuid);
            m.log().error("전직 시험 준비 실패: {}", uuid, ex);
            result.complete(AdvanceResult.FAILED);
            return;
        }
        if (submission == null) {
            m.busy().remove(uuid);
            result.complete(AdvanceResult.CANCELLED);
            return;
        }
        SeasonId season = hp.season();
        String ref = "adv:" + season.value() + ":" + uuid + ":" + target.level();
        CompletableFuture<Result<List<Long>, LedgerError>> payment;
        try {
            payment =
                    m.api()
                            .currency()
                            .atomic(
                                    List.of(
                                            new LedgerEntry(
                                                    uuid,
                                                    Currency.GOLD,
                                                    -cost,
                                                    LedgerReason.JOB_ADVANCE,
                                                    ref)),
                                    c -> {
                                        JobsRepository.updateJob(c, uuid, season, line, target);
                                        submission.write(c);
                                    });
        } catch (RuntimeException ex) {
            payment = CompletableFuture.failedFuture(ex);
        }
        m.api().players().holdSession(uuid, payment);
        var _ =
                payment.whenCompleteAsync(
                        (r, error) -> {
                            m.busy().remove(uuid);
                            AdvanceResult outcome = AdvanceResult.FAILED;
                            try {
                                if (error != null) {
                                    m.log().error("전직 처리 실패: {}", uuid, error);
                                } else if (r
                                        instanceof
                                        Result.Err<List<Long>, LedgerError>(LedgerError reason)) {
                                    if (reason == LedgerError.INSUFFICIENT_FUNDS)
                                        outcome = AdvanceResult.NOT_ENOUGH_GOLD;
                                } else {
                                    outcome = AdvanceResult.OK;
                                    // Experience from the exam must use the new tier's level cap.
                                    if (hp.equals(m.api().players().get(uuid).orElse(null))
                                            && !m.api().players().frozen(uuid)) {
                                        afterAdvance(hp, target, line);
                                    }
                                }
                            } finally {
                                try {
                                    submission.settle(outcome == AdvanceResult.OK);
                                } finally {
                                    result.complete(outcome);
                                }
                            }
                        },
                        m.tasks().main());
    }

    /** Main thread after commit: cache → automatic passives → apply overflow → event → cutscene. */
    void afterAdvance(HarborPlayer hp, JobTier target, JobLine line) {
        hp.setJob(line, target, hp.level(), hp.exp());
        m.rebuildModifiers(hp);
        JobsData data = m.data(hp);
        if (data.overflowExp() > 0) {
            hp.set(JobsManager.COMPONENT, data.withOverflow(0));
            m.addExp(hp, data.overflowExp());
        }
        Bukkit.getPluginManager().callEvent(new JobAdvancedEvent(hp.uuid(), target, line));
        Player player = Bukkit.getPlayer(hp.uuid());
        if (player != null) {
            String name =
                    m.lineDef(line)
                            .map(d -> d.name(target.level()))
                            .orElseGet(
                                    () ->
                                            m.api()
                                                    .messages()
                                                    .plainText("display_fallback." + line.key()));
            var cutscene = m.advanceCutscene();
            if (cutscene != null && cutscene.test(player)) {
                m.api()
                        .messages()
                        .send(player, "jobs.advance.done", Placeholder.unparsed("job", name));
                return;
            }
            HarborSounds.play(player, "harbor:ui.job_change"); // '15. Sound' 4.5 job advancement
            burst(Objects.requireNonNull(player.getLocation()), GOLD);
            Sequence.of(m.plugin(), player)
                    .run(
                            p ->
                                    m.api()
                                            .ui()
                                            .title(
                                                    p,
                                                    m.api()
                                                            .messages()
                                                            .get("jobs.advance.cutscene_title"),
                                                    Component.text(name),
                                                    Duration.ofMillis(500),
                                                    Duration.ofSeconds(3),
                                                    Duration.ofSeconds(1)))
                    .waitTicks(60)
                    .run(
                            p ->
                                    m.api()
                                            .messages()
                                            .send(
                                                    p,
                                                    "jobs.advance.done",
                                                    Placeholder.unparsed("job", name)))
                    .start();
        }
    }

    /** Keep the camera outside any volumetric effect on ordinary level gains. */
    void levelUpBurst(Player player) {
        m.api()
                .fx()
                .effect(
                        levelRing(Objects.requireNonNull(player.getLocation())),
                        BURST_VIEW,
                        FxOption.STORY);
    }

    static FxService.Effect levelRing(Location feet) {
        return new FxService.Effect(FxShared.K_SHOCK, 3, feet, 3, 0, 0, 24, LEVEL_RING);
    }

    /**
     * Advancement burst without the cutscene (the cutscene plays the same from its fx cues): a gold
     * ring spreads from the player's feet and fades while a beam shoots up from them. Sizes and
     * times are proposed values, the same as cutscenes/job_advance.yml.
     */
    private void burst(Location feet, int color) {
        m.api()
                .fx()
                .effect(
                        new FxService.Effect(FxShared.K_SHOCK, 0, feet, 7, 0, 0, 30, color),
                        BURST_VIEW,
                        FxOption.STORY);
        m.api()
                .fx()
                .effect(
                        new FxService.Effect(
                                FxShared.K_PILLAR,
                                FxShared.PILLAR_RISE,
                                feet,
                                0.8,
                                28,
                                0,
                                70,
                                color),
                        BURST_VIEW,
                        FxOption.STORY);
    }
}
