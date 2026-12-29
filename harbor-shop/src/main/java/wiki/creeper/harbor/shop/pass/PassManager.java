package wiki.creeper.harbor.shop.pass;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.SeasonPassService;
import wiki.creeper.harbor.shop.api.event.SeasonPassLevelUpEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.PassDef;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlLedger;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.pearl.PearlTx;
import wiki.creeper.harbor.shop.pearl.ShopReject;

/**
 * Season pass "Voyage Log" (SeasonPassService implementation, docs 20 12.4). Exp is raised in
 * memory first and saved through the write-behind queue (key player:&lt;uuid&gt;:shop_pass, up to 5
 * seconds of loss tolerated). Level rewards are granted only once in an immediate transaction
 * together with the season_pass_claim unique key. Premium and level purchases share one transaction
 * with the pearl deduction. Past seasons' passes are not sold (only the current season's pass is
 * handled).
 */
public final class PassManager implements SeasonPassService, Listener {

    private record Source(Plugin owner, String key) {}

    /** Reward grant result. */
    record Claimed(Set<String> keys, Set<HarborId> cosmetics, long pearls, List<String> titles) {}

    private final ShopRuntime rt;
    private final PearlManager pearls;
    private final CosmeticManager cosmetics;
    private final Set<Source> sources = ConcurrentHashMap.newKeySet();

    public PassManager(ShopRuntime rt, PearlManager pearls, CosmeticManager cosmetics) {
        this.rt = rt;
        this.pearls = pearls;
        this.cosmetics = cosmetics;
    }

    public static Component bar(int percent) {
        int filled = percent / 10;
        return Component.text("|".repeat(filled), TextColor.color(0x51e3cf))
                .append(Component.text("|".repeat(10 - filled), TextColor.color(0x536d87)));
    }

    public Optional<Component> hudLine(UUID player) {
        ShopProfile.Pass p = pass(player);
        return rt.currentPass()
                .filter(def -> def.season() == p.season())
                .map(
                        def -> {
                            int level = PassMath.level(def, p.exp(), p.bought());
                            var label = Placeholder.unparsed("level", String.valueOf(level));
                            if (level == def.levels())
                                return rt.api().messages().get("shop.pass.finish", label);
                            int percent =
                                    (int)
                                            (100L
                                                    * PassMath.progress(def, p.exp(), p.bought())
                                                    / def.expPerLevel());
                            Component bar = bar(percent);
                            return rt.api()
                                    .messages()
                                    .get(
                                            "shop.pass.hud",
                                            label,
                                            Placeholder.component("bar", bar),
                                            Placeholder.unparsed(
                                                    "percent", String.valueOf(percent)));
                        });
    }

    // ------------------------------------------------------------------ Queries

    private ShopProfile.Pass pass(UUID player) {
        return rt.profile(player).pass();
    }

    @Override
    public int level(UUID player) {
        return rt.currentPass()
                .map(def -> PassMath.level(def, pass(player).exp(), pass(player).bought()))
                .orElse(0);
    }

    @Override
    public long exp(UUID player) {
        return pass(player).exp();
    }

    @Override
    public int premium(UUID player) {
        return pass(player).premium();
    }

    // ------------------------------------------------------------------ Exp

    @Override
    public boolean addExp(UUID player, String source, int units) {
        Optional<PassDef> def = rt.currentPass();
        if (def.isEmpty() || units <= 0 || rt.online(player).isEmpty()) {
            return false;
        }
        long amount = (long) def.get().exp(source) * units;
        if (amount <= 0) {
            return false;
        }
        return applyProgress(player, def.get(), amount, pass(player).missions());
    }

    /** Progress all missions simultaneously, with no menu or acceptance prerequisite. */
    public void caught(Player player, boolean uncommon) {
        UUID id = player.getUniqueId();
        var found = rt.currentPass();
        if (found.isEmpty() || pass(id).season() != found.get().season()) return;
        var def = found.get();
        var before = pass(id).missions().current(rt.api().time());
        var after = before.caught(uncommon);
        if (after.equals(before)) return;
        var finished = after.completedSince(before);
        long amount =
                finished.stream()
                        .mapToLong(goal -> def.exp(goal.weekly() ? "quest_weekly" : "quest_daily"))
                        .sum();
        if (!applyProgress(id, def, amount, after)) return;
        for (var goal : finished) {
            rt.api()
                    .messages()
                    .send(
                            player,
                            "shop.pass.mission_done",
                            Placeholder.component(
                                    "mission",
                                    rt.api().messages().get("shop.pass.goal_" + goal.key())),
                            Placeholder.unparsed(
                                    "amount",
                                    String.valueOf(
                                            def.exp(
                                                    goal.weekly()
                                                            ? "quest_weekly"
                                                            : "quest_daily"))));
        }
    }

    private boolean applyProgress(UUID player, PassDef def, long amount, PassMissions missions) {
        ShopProfile.Pass before = pass(player);
        if (before.season() != def.season()) return false;
        int oldLevel = PassMath.level(def, before.exp(), before.bought());
        long exp = PassMath.addExp(before.exp(), amount);
        rt.update(player, p -> p.withPass(p.pass().withProgress(exp, missions)));
        int newLevel = PassMath.level(def, exp, before.bought());
        int season = def.season();
        rt.api()
                .writeBehind()
                .enqueue(
                        "player:" + player + ":shop_pass:" + season,
                        c ->
                                ShopRepository.savePassExp(
                                        c, player, season, exp, newLevel, missions));
        if (newLevel > oldLevel) leveledUp(player, season, oldLevel, newLevel, false);
        return true;
    }

    @Override
    public PassExpSink registerSource(Plugin owner, String source) {
        sources.add(new Source(owner, source));
        return new PassExpSink() {
            @Override
            public String source() {
                return source;
            }

            @Override
            public boolean award(UUID player, int units) {
                return owner.isEnabled() && addExp(player, source, units);
            }
        };
    }

    @Override
    public Set<String> sources() {
        Set<String> keys = new HashSet<>();
        sources.removeIf(s -> !s.owner().isEnabled());
        sources.forEach(s -> keys.add(s.key()));
        rt.currentPass()
                .ifPresent(
                        d ->
                                d.expSources().keySet().stream()
                                        .filter(
                                                k ->
                                                        k.equals("quest_daily")
                                                                || k.equals("quest_weekly"))
                                        .forEach(keys::add));
        return keys;
    }

    private void leveledUp(UUID player, int season, int from, int to, boolean bought) {
        rt.call(new SeasonPassLevelUpEvent(player, season, from, to, bought));
        Player online = Bukkit.getPlayer(player);
        if (online != null) {
            rt.api()
                    .messages()
                    .send(
                            online,
                            "shop.pass.level_up",
                            Placeholder.unparsed("level", String.valueOf(to)));
        }
        claim(player);
    }

    // ------------------------------------------------------------------ Rewards

    /** Grants all available rewards (on reaching a level, buying premium, or joining). */
    public void claim(UUID player) {
        Optional<PassDef> def = rt.currentPass();
        if (def.isEmpty()) {
            return;
        }
        ShopProfile.Pass p = pass(player);
        int level = PassMath.level(def.get(), p.exp(), p.bought());
        if (PassMath.claimable(def.get(), level, p.premium(), p.claimed()).isEmpty()) {
            return;
        }
        var _ =
                pearls.transact(tx -> claimInTx(tx, player, def.get(), p, -1))
                        .thenAccept(
                                outcome -> {
                                    if (outcome.result()
                                            instanceof
                                            Result.Ok<Claimed, PearlManager.Failure>(Claimed c)) {
                                        afterClaim(player, c, def.get().season());
                                    }
                                });
    }

    /**
     * Grants rewards inside a transaction. Locks the pass row and determines the level from the
     * larger of the DB exp and the cached exp. Already-claimed rewards are skipped via the
     * season_pass_claim unique key.
     *
     * @param forcedPremium if 0 or more, compute with this premium tier (right after purchase)
     */
    static Claimed claimInTx(
            PearlTx tx, UUID player, PassDef def, ShopProfile.Pass cache, int forcedPremium)
            throws SQLException {
        ShopProfile.Pass row = ShopRepository.lockPass(tx.connection(), player, def.season());
        long exp = Math.max(row.exp(), cache.exp());
        int level = PassMath.level(def, exp, row.bought());
        int premium = forcedPremium >= 0 ? forcedPremium : row.premium();
        ShopRepository.savePassExp(
                tx.connection(), player, def.season(), exp, level, cache.missions());
        return grantRewards(
                tx, player, def, PassMath.claimable(def, level, premium, row.claimed()));
    }

    /** Grants the reward list (only those whose claim row was newly inserted). */
    static Claimed grantRewards(PearlTx tx, UUID player, PassDef def, List<PassDef.Reward> rewards)
            throws SQLException {
        Set<String> keys = new HashSet<>();
        Set<HarborId> cosmetics = new HashSet<>();
        List<String> titles = new ArrayList<>();
        long pearlSum = 0;
        for (PassDef.Reward reward : rewards) {
            if (!ShopRepository.insertClaim(
                    tx.connection(), player, def.season(), reward.level(), reward.claimKey())) {
                keys.add(PassMath.claimKey(reward));
                continue;
            }
            keys.add(PassMath.claimKey(reward));
            String ref = "pass:" + def.season() + ":" + reward.level() + ":" + reward.claimKey();
            HarborId cosmetic = reward.cosmetic();
            String title = reward.title();
            if (cosmetic != null) {
                if (ShopRepository.insertOwned(tx.connection(), player, cosmetic, "PASS", ref)) {
                    cosmetics.add(cosmetic);
                }
            } else if (reward.pearls() > 0) {
                tx.apply(
                        PearlLedger.Change.credit(
                                player, reward.pearls(), LedgerReason.PASS_REWARD, ref, false));
                pearlSum += reward.pearls();
            } else if (title != null) {
                titles.add(title);
            }
        }
        return new Claimed(keys, cosmetics, pearlSum, titles);
    }

    private void afterClaim(UUID player, Claimed claimed, int season) {
        rt.update(player, p -> p.withPass(p.pass().withClaimed(claimed.keys())));
        cosmetics.granted(player, claimed.cosmetics(), "PASS");
        for (String title : claimed.titles()) {
            var _ =
                    SeasonServices.titles()
                            .grant(player, TitleId.of(title), "pass:" + season + ":" + title);
        }
        Player p = Bukkit.getPlayer(player);
        if (p == null) {
            return;
        }
        for (HarborId c : claimed.cosmetics()) {
            rt.api()
                    .messages()
                    .send(
                            p,
                            "shop.pass.reward_cosmetic",
                            Placeholder.unparsed(
                                    "name",
                                    rt.cosmetic(c)
                                            .map(CosmeticDef::name)
                                            .orElseGet(() -> ContentNames.plain(c))));
        }
        if (claimed.pearls() > 0) {
            rt.api()
                    .messages()
                    .send(
                            p,
                            "shop.pass.reward_pearls",
                            Placeholder.unparsed("amount", String.valueOf(claimed.pearls())));
        }
    }

    // ------------------------------------------------------------------ Purchases

    /** Purchase result (new state). */
    record Purchase(int premium, int bought, int level, Claimed claimed) {}

    /** Raises the premium tier (1 premium · 2 premium+). */
    public CompletableFuture<Optional<String>> buyPremium(
            Player player, PassMath.Offer offer, UUID orderId) {
        return purchase(player, orderId, "PASS_PREMIUM", offer.to(), 0, offer);
    }

    /** Buys n levels (only advances reward cosmetics). */
    public CompletableFuture<Optional<String>> buyLevels(Player player, int count, UUID orderId) {
        return purchase(player, orderId, "PASS_LEVEL", -1, count, null);
    }

    /**
     * @return failure message key (empty on success)
     */
    private CompletableFuture<Optional<String>> purchase(
            Player player,
            UUID orderId,
            String kind,
            int targetPremium,
            int levels,
            PassMath.@org.jspecify.annotations.Nullable Offer offer) {
        UUID uuid = player.getUniqueId();
        Optional<PassDef> found = rt.currentPass();
        if (found.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.of("shop.pass.none"));
        }
        PassDef def = found.get();
        ShopProfile.Pass cache = pass(uuid);
        int oldLevel = level(uuid);
        return pearls.transact(
                        tx -> {
                            tx.requireUnlocked(uuid);
                            ShopProfile.Pass row =
                                    ShopRepository.lockPass(tx.connection(), uuid, def.season());
                            long exp = Math.max(row.exp(), cache.exp());
                            int premium = row.premium();
                            int bought = row.bought();
                            long price;
                            LedgerReason reason;
                            String target;
                            if (targetPremium >= 0) {
                                var current =
                                        PassMath.offer(
                                                def,
                                                premium,
                                                targetPremium,
                                                PassMath.level(def, exp, bought),
                                                targetPremium == PassMath.PREMIUM_PLUS
                                                        ? ShopRepository.owned(
                                                                tx.connection(), uuid)
                                                        : java.util.Set.of());
                                if (!current.equals(offer))
                                    throw new ShopReject("shop.pass.changed");
                                price = current.price();
                                bought += current.steps();
                                premium = targetPremium;
                                reason = LedgerReason.PASS_PREMIUM;
                                target = def.id().path() + ":premium" + targetPremium;
                            } else {
                                price = PassMath.levelPrice(def, exp, bought, levels);
                                bought += levels;
                                reason = LedgerReason.PASS_LEVEL_BUY;
                                target = def.id().path() + ":level+" + levels;
                            }
                            if (price <= 0) {
                                throw new ShopReject("shop.pass.invalid");
                            }
                            if (!ShopRepository.insertOrder(
                                    tx.connection(), orderId, uuid, kind, target, price, null)) {
                                throw new ShopReject("shop.error.duplicate");
                            }
                            tx.apply(
                                    PearlLedger.Change.debit(
                                            uuid, price, reason, "order:" + orderId));
                            int level = PassMath.level(def, exp, bought);
                            ShopRepository.updatePassPurchase(
                                    tx.connection(), uuid, def.season(), premium, bought, level);
                            ShopRepository.savePassExp(
                                    tx.connection(),
                                    uuid,
                                    def.season(),
                                    exp,
                                    level,
                                    cache.missions());
                            Claimed claimed =
                                    grantRewards(
                                            tx,
                                            uuid,
                                            def,
                                            PassMath.claimable(def, level, premium, row.claimed()));
                            return new Purchase(premium, bought, level, claimed);
                        })
                .thenApply(
                        outcome ->
                                switch (outcome.result()) {
                                    case Result.Ok<Purchase, PearlManager.Failure>(Purchase p) -> {
                                        rt.update(
                                                uuid,
                                                prof ->
                                                        prof.withPass(
                                                                prof.pass()
                                                                        .withPurchase(
                                                                                p.bought(),
                                                                                p.premium())));
                                        afterClaim(uuid, p.claimed(), def.season());
                                        if (p.level() > oldLevel) {
                                            rt.call(
                                                    new SeasonPassLevelUpEvent(
                                                            uuid,
                                                            def.season(),
                                                            oldLevel,
                                                            p.level(),
                                                            true));
                                        }
                                        yield Optional.<String>empty();
                                    }
                                    case Result.Err<Purchase, PearlManager.Failure>(
                                                    PearlManager.Failure f) ->
                                            Optional.of(f.messageKey());
                                });
    }

    /** Admin: grants exp directly (source admin). */
    public boolean adminExp(UUID player, long amount) {
        Optional<PassDef> def = rt.currentPass();
        if (def.isEmpty() || rt.online(player).isEmpty() || amount <= 0) {
            return false;
        }
        return applyProgress(player, def.get(), amount, pass(player).missions());
    }

    /** Re-reads pass state changed on another server (exp keeps the larger value). */
    public void refresh(UUID player) {
        int season = rt.season();
        var _ =
                rt.db(c -> ShopRepository.pass(c, player, season))
                        .thenAccept(
                                row ->
                                        rt.update(
                                                player,
                                                p ->
                                                        p.withPass(
                                                                new ShopProfile.Pass(
                                                                        season,
                                                                        Math.max(
                                                                                row.exp(),
                                                                                p.pass().exp()),
                                                                        row.bought(),
                                                                        row.premium(),
                                                                        row.claimed(),
                                                                        row.missions().revision()
                                                                                        > p.pass()
                                                                                                .missions()
                                                                                                .revision()
                                                                                ? row.missions()
                                                                                : p.pass()
                                                                                        .missions()))));
    }
}
