package wiki.creeper.harbor.fishing.session;

import static wiki.creeper.harbor.fishing.session.FishingManager.COMPONENT;
import static wiki.creeper.harbor.fishing.session.FishingManager.loc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.redis.Channels;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.Yoonseul;
import wiki.creeper.harbor.fishing.api.CatchOptions;
import wiki.creeper.harbor.fishing.api.CatchPresentationOverride;
import wiki.creeper.harbor.fishing.api.CatchResult;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.CollectionProvider;
import wiki.creeper.harbor.fishing.api.TreasureDropHook;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.fishing.api.event.QualityRolledEvent;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.content.JunkTable;
import wiki.creeper.harbor.fishing.data.DailyCatch;
import wiki.creeper.harbor.fishing.data.FishingData;
import wiki.creeper.harbor.fishing.data.FishingRepository;
import wiki.creeper.harbor.fishing.present.CatchPresenter;
import wiki.creeper.harbor.fishing.roll.JunkRoller;
import wiki.creeper.harbor.fishing.roll.QualityRoller;
import wiki.creeper.harbor.jobs.api.ExpGrant;
import wiki.creeper.harbor.jobs.api.ExpSource;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.jobs.api.Practice;

/**
 * Catch result (docs 20 3.4 RESULT): size/quality, species item, legendary pity reset, junk and
 * treasure maps, job EXP, celebration presentation and server-wide announcement. createCatch for
 * Boss is also built here. Main thread only.
 */
final class CatchRewards {

    private final HarborApi api;
    private final JobsService jobs;
    private final Logger log;
    private final CastContext ctx;
    private final FishingGear gear;
    private final CatchPresenter presenter;
    private final RandomGenerator random;
    private @Nullable TreasureDropHook treasureHook;
    private @Nullable CatchPresentationOverride presentation;

    CatchRewards(
            HarborApi api,
            JobsService jobs,
            Logger log,
            CastContext ctx,
            FishingGear gear,
            CatchPresenter presenter,
            RandomGenerator random) {
        this.api = api;
        this.jobs = jobs;
        this.log = log;
        this.ctx = ctx;
        this.gear = gear;
        this.presenter = presenter;
        this.random = random;
    }

    void registerTreasureHook(TreasureDropHook hook) {
        this.treasureHook = hook;
    }

    void registerPresentation(CatchPresentationOverride override) {
        this.presentation = override;
    }

    /** FishingService.createCatch (catches outside the minigame, e.g. Boss). */
    Optional<CatchResult> createCatch(Player player, FishId fishId, CatchOptions options) {
        Optional<FishDef> def = api.content().snapshot().get(FishDef.TYPE, fishId.id());
        if (def.isEmpty()) {
            return Optional.empty();
        }
        FishDef fish = def.get();
        UUID uuid = player.getUniqueId();
        HarborPlayer hp = api.players().get(player);
        FishingBalance b = ctx.balance();
        Quality cap = jobs.qualityCap(uuid);
        QualityRoller.Rolled rolled =
                QualityRoller.roll(
                        fish, ctx.stat(uuid, "size_luck") + options.extraLuck(), cap, b, random);
        int stars = Math.min(cap.stars(), rolled.quality().stars() + options.qualityBonusStars());
        QualityRolledEvent qualityEvent =
                new QualityRolledEvent(
                        player, fish, rolled.sizeCm(), Quality.of(stars), rolled.capped());
        Bukkit.getPluginManager().callEvent(qualityEvent);
        Instant now = Instant.now();
        ItemStack stack = null;
        HarborItem.Fish info;
        if (fish.releaseOnly()) {
            info =
                    new HarborItem.Fish(
                            fish.id(),
                            qualityEvent.sizeCm(),
                            qualityEvent.quality(),
                            hp.ref(),
                            hp.season(),
                            now,
                            null,
                            1);
        } else {
            stack =
                    api.items()
                            .createFish(
                                    fish,
                                    qualityEvent.sizeCm(),
                                    qualityEvent.quality(),
                                    hp.ref(),
                                    now);
            info = readFish(stack, fish, qualityEvent, hp, now);
        }
        if (options.fireCaughtEvent()) {
            CollectionProvider provider = ctx.collection();
            boolean firstCatch = provider != null && !provider.hasCaught(uuid, fish.id());
            Bukkit.getPluginManager()
                    .callEvent(
                            new FishCaughtEvent(
                                    player,
                                    fish,
                                    info,
                                    fish.region(),
                                    fish.releaseOnly(),
                                    firstCatch,
                                    rolled.capped(),
                                    CatchSource.BOSS));
        }
        return Optional.of(new CatchResult(stack, info, rolled.capped()));
    }

    private HarborItem.Fish readFish(
            ItemStack stack, FishDef fish, QualityRolledEvent q, HarborPlayer hp, Instant now) {
        return api.items()
                .read(stack)
                .filter(i -> i instanceof HarborItem.Fish)
                .map(i -> (HarborItem.Fish) i)
                .orElse(
                        new HarborItem.Fish(
                                fish.id(),
                                q.sizeCm(),
                                q.quality(),
                                hp.ref(),
                                hp.season(),
                                now,
                                null,
                                1));
    }

    // ------------------------------------------------------------------ Result (success)

    void catchFish(
            Player player,
            FishingSession s,
            FishDef fish,
            RegionId region,
            @Nullable Location hookLoc) {
        UUID uuid = player.getUniqueId();
        HarborPlayer hp = api.players().get(player);
        FishingBalance b = ctx.balance();
        Quality cap = jobs.qualityCap(uuid);
        QualityRoller.Rolled rolled =
                QualityRoller.roll(
                        fish,
                        ctx.stat(uuid, "size_luck"),
                        cap,
                        b,
                        random,
                        s.rodSizeLuck,
                        b.trophyChance(s.rodSizeLuck));
        Quality forced = s.forcedQuality;
        if (forced != null) {
            rolled = new QualityRoller.Rolled(rolled.sizeCm(), forced, false);
            s.forcedQuality = null;
        }
        if (rolled.capped()) {
            hp.set(COMPONENT, hp.get(COMPONENT).withMissedBig(hp.get(COMPONENT).missedBig() + 1));
            api.ui().actionBar(player, api.messages().get("fishing.missed_big"));
        }
        QualityRolledEvent qualityEvent =
                new QualityRolledEvent(
                        player, fish, rolled.sizeCm(), rolled.quality(), rolled.capped());
        Bukkit.getPluginManager().callEvent(qualityEvent);

        CollectionProvider provider = ctx.collection();
        boolean firstCatch = provider != null && !provider.hasCaught(uuid, fish.id());
        Instant now = Instant.now();
        boolean[] record = new boolean[1];
        HarborItem.Fish caught;
        ItemStack visual = null;
        boolean notified = false;
        boolean rare =
                !fish.releaseOnly()
                        && fish.model().startsWith("harbor:fish/")
                        && api.mail().isPresent()
                        && wiki.creeper.harbor.core.api.ItemModels.available(
                                api.content().snapshot(), Yoonseul.model(fish))
                        && rolls(b.balance().number("fishing.yoonseul_chance", 0.001), random);

        if (fish.releaseOnly()) {
            caught =
                    new HarborItem.Fish(
                            fish.id(),
                            qualityEvent.sizeCm(),
                            qualityEvent.quality(),
                            hp.ref(),
                            hp.season(),
                            now,
                            null,
                            1);
            api.messages()
                    .send(
                            player,
                            "fishing.result.released",
                            Placeholder.unparsed("name", fish.name()));
        } else {
            ItemStack stack =
                    rare
                            ? api.items()
                                    .createYoonseul(
                                            Yoonseul.skin(fish),
                                            qualityEvent.sizeCm(),
                                            qualityEvent.quality(),
                                            hp.ref(),
                                            now)
                            : api.items()
                                    .createFish(
                                            fish,
                                            qualityEvent.sizeCm(),
                                            qualityEvent.quality(),
                                            hp.ref(),
                                            now);
            caught = readFish(stack, fish, qualityEvent, hp, now);
            // Inventory insertion can mutate the stack. Never animate a live inventory item.
            if (s.settings.intensity() > 0) visual = stack.clone();
            notified =
                    rare
                            || (!fish.grade().isAtLeast(Grade.LEGENDARY)
                                    && ActivityFeed.offer(
                                            player,
                                            new ActivityFeed.Entry(
                                                    "낚시",
                                                    fish.name(),
                                                    1,
                                                    caught.sizeCm(),
                                                    caught.quality().stars())));
            if (rare) {
                var ref = java.util.Objects.requireNonNull(caught.uid()).toString();
                var mail = api.mail().orElseThrow();
                var send = mail.sendItemInTx(uuid, stack, "yoonseul", ref);
                deliverRare(player, fish, caught, mail, send, ref, 0, record);
                if (hookLoc != null
                        && s.settings.intensity() > 0
                        && player.getWorld().equals(hookLoc.getWorld()))
                    player.spawnParticle(
                            org.bukkit.Particle.END_ROD,
                            hookLoc.clone().add(0, .15, 0),
                            9,
                            .19,
                            .09,
                            .19,
                            .025);
            } else gear.give(player, stack, true);
            if (fish.grade().compareTo(Grade.LEGENDARY) >= 0) {
                // The legendary pity reset and mythic server count are written immediately, so save
                // the caught fish soon too (if the server dies, only the fish is lost)
                api.players().saveSoon(uuid);
            }
        }
        if (fish.grade() == Grade.LEGENDARY) {
            // Legendary catch: reset that species' pity counter to 0 immediately
            hp.set(COMPONENT, hp.get(COMPONENT).withPity(fish.id(), 0));
            var _ =
                    api.database()
                            .asyncVoid(
                                    c ->
                                            FishingRepository.resetPity(
                                                    c, uuid, hp.season(), fish.id()));
        }
        gear.damageRod(player);
        junk(player, region, hookLoc);
        // Proposed: litter is a separate bonus roll, never a relic or a treasure map.
        if (random.nextDouble() < b.balance().number("fishing.cleanup_chance", 0.03)) {
            int season = hp.season().value();
            var _ =
                    api.database()
                            .asyncVoid(
                                    c -> {
                                        try (var ps =
                                                c.prepareStatement(
                                                        "INSERT INTO fishing_cleanup (season,uuid,recovered) VALUES (?,?,1) ON DUPLICATE KEY UPDATE recovered=recovered+1")) {
                                            ps.setInt(1, season);
                                            ps.setString(2, uuid.toString());
                                            ps.executeUpdate();
                                        }
                                    })
                            .exceptionally(
                                    error -> {
                                        log.error("쓰레기 수거 기록 저장 실패", error);
                                        return null;
                                    });
            api.messages().send(player, "fishing.cleanup");
        }
        // Today's catch summary (/낚시 요약, quick actions menu)
        FishingData data = hp.get(COMPONENT);
        DailyCatch daily = data.daily();
        LocalDate today = b.today();
        hp.set(
                COMPONENT,
                data.withDaily(
                        (daily == null ? DailyCatch.empty(today) : daily)
                                .add(today, fish.id(), fish.grade(), qualityEvent.sizeCm())));

        var event =
                new FishCaughtEvent(
                        player,
                        fish,
                        caught,
                        region,
                        fish.releaseOnly(),
                        firstCatch,
                        rolled.capped());
        Bukkit.getPluginManager().callEvent(event);
        record[0] = event.personalRecord();
        jobs.practice(uuid, Practice.ROD, 1);
        if (fish.grade().isAtLeast(Grade.RARE)) jobs.practice(uuid, Practice.RARE_CATCH, 1);
        // EXP: grade base × region multiplier × first-catch multiplier (first encounter +1 per
        // rank)
        double exp = b.gradeExp(fish.grade()) * b.regionExpMult(region.id().name());
        if (firstCatch) {
            exp *= b.firstCatchMult(fish.grade()) + ctx.stat(uuid, "first_catch_exp_bonus");
        }
        long gained = jobs.grantExp(uuid, new ExpGrant(ExpSource.FISHING, exp, region, null));
        if (gained > 0) ActivityFeed.offer(player, ActivityFeed.Entry.amount("경험치", "낚시", gained));
        if (qualityEvent.quality().stars() >= 4) {
            jobs.claimTierFirstQuality(uuid, qualityEvent.quality());
        }
        celebrate(
                player,
                s,
                rare ? Yoonseul.skin(fish) : fish,
                caught,
                firstCatch,
                rolled.capped(),
                hookLoc,
                visual,
                notified);
    }

    /**
     * Junk: rolled separately from the region table and given in addition; treasure maps go through
     * the World extension point.
     */
    private void junk(Player player, RegionId region, @Nullable Location hookLoc) {
        JunkTable table = api.content().snapshot().single(JunkTable.TYPE);
        TreasureDropHook hook = treasureHook;
        JunkRoller.Drops drops =
                JunkRoller.roll(
                        table,
                        region,
                        ctx.stat(player.getUniqueId(), "treasure_map_chance"),
                        hook != null,
                        random);
        for (JunkTable.Entry entry : drops.items()) {
            api.content()
                    .snapshot()
                    .get(ItemDef.TYPE, entry.item().id())
                    .ifPresent(
                            def -> {
                                gear.give(player, api.items().create(def, entry.amount()));
                            });
        }
        if (drops.treasure() && hook != null) {
            try {
                hook.onTreasureMap(player, hookLoc == null ? loc(player) : hookLoc, region);
            } catch (RuntimeException e) {
                log.warn("TreasureDropHook 오류: {}", String.valueOf(e));
            }
        }
    }

    static boolean rolls(double probability, RandomGenerator random) {
        return probability > 0 && probability <= 1 && random.nextDouble() < probability;
    }

    private void deliverRare(
            Player p,
            FishDef f,
            HarborItem.Fish info,
            wiki.creeper.harbor.core.api.MailService mail,
            wiki.creeper.harbor.common.db.SqlConsumer send,
            String ref,
            int attempt,
            boolean[] record) {
        var owner = info.catcher().uuid();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT 1 FROM fish_ledger WHERE item_uuid=?")) {
                                        ps.setString(1, ref);
                                        try (var rs = ps.executeQuery()) {
                                            if (rs.next()) return new Yoonseul.Found(false, false);
                                        }
                                    }
                                    wiki.creeper.harbor.core.item.FishLedger.insert(
                                            c, UUID.fromString(ref), info);
                                    send.accept(c);
                                    return Yoonseul.discover(c, info);
                                })
                        .whenCompleteAsync(
                                (found, error) -> {
                                    if (error != null) {
                                        log.error("윤슬 지급 실패 {} {}", owner, ref, error);
                                        if (attempt < 5) {
                                            var _ =
                                                    gear.tasks.later(
                                                            20L << attempt,
                                                            () ->
                                                                    deliverRare(
                                                                            p,
                                                                            f,
                                                                            info,
                                                                            mail,
                                                                            send,
                                                                            ref,
                                                                            attempt + 1,
                                                                            record));
                                        } else if (p.isOnline())
                                            p.sendMessage("윤슬 지급 지연 · 관리자에게 문의해 주세요. " + ref);
                                        return;
                                    }
                                    if (found.server())
                                        api.bus()
                                                .publish(
                                                        Channels.ANNOUNCEMENTS,
                                                        new Channels.Announcement(
                                                                "<aqua>✦ "
                                                                        + info.catcher().name()
                                                                        + " 님이 서버 최초로 윤슬 "
                                                                        + f.name()
                                                                        + "를 발견했습니다!</aqua>"));
                                    if (!p.isOnline()) {
                                        mail.notifyArrived(owner);
                                        return;
                                    }
                                    p.sendMessage(
                                            Component.text(
                                                    (found.personal() ? "처음 보는 빛이에요! " : "")
                                                            + "✦ "
                                                            + f.name()
                                                            + " · "
                                                            + info.sizeCm()
                                                            + "cm"
                                                            + (record[0] ? " · 개인 신기록!" : ""),
                                                    net.kyori.adventure.text.format.NamedTextColor
                                                            .AQUA));
                                    var _ =
                                            mail.autoClaimItem(p, "yoonseul", ref)
                                                    .whenCompleteAsync(
                                                            (ok, e) -> {
                                                                if (!Boolean.TRUE.equals(ok)) {
                                                                    mail.notifyArrived(owner);
                                                                    if (p.isOnline())
                                                                        p.sendMessage(
                                                                                "✦ "
                                                                                        + f.name()
                                                                                        + "를 우편함에서 받아 주세요.");
                                                                }
                                                            },
                                                            gear.tasks.main());
                                },
                                gear.tasks.main());
    }

    private void celebrate(
            Player player,
            FishingSession s,
            FishDef fish,
            HarborItem.Fish caught,
            boolean firstCatch,
            boolean capped,
            @Nullable Location hookLoc,
            @Nullable ItemStack visual,
            boolean notified) {
        String size = String.format(Locale.ROOT, "%.1f", caught.sizeCm());
        Component line =
                api.messages()
                        .get(
                                "fishing.result.caught",
                                Placeholder.unparsed("name", fish.name()),
                                Placeholder.unparsed("size", size),
                                Placeholder.component(
                                        "quality",
                                        QualityStars.of(
                                                caught.quality(),
                                                api.content().snapshot().single(Balance.TYPE))));
        if (!notified) player.sendMessage(line);
        // Size reveal (action bar / title / measuring animation) follows the grade preset measure
        presenter.caught(
                player,
                fish,
                caught.sizeCm(),
                caught.quality(),
                firstCatch,
                capped,
                s.settings.intensity(),
                s.settings.dialog(),
                caught.yoonseul() ? null : presentation,
                hookLoc,
                visual);
        if (!caught.yoonseul() && fish.grade().isAtLeast(Grade.LEGENDARY)) {
            String key =
                    fish.grade() == Grade.MYTHIC
                            ? "fishing.announce.mythic"
                            : "fishing.announce.legendary";
            Component announce =
                    api.messages()
                            .get(
                                    key,
                                    Placeholder.unparsed("player", player.getName()),
                                    Placeholder.unparsed("name", fish.name()),
                                    Placeholder.unparsed("size", size));
            api.bus()
                    .publish(
                            Channels.ANNOUNCEMENTS,
                            new Channels.Announcement(
                                    MiniMessage.miniMessage().serialize(announce)));
        }
    }
}
