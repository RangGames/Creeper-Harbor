package wiki.creeper.harbor.npc.affinity;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.FlagService.Marker;
import wiki.creeper.harbor.core.api.FlagService.Scope;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.AffinityChange;
import wiki.creeper.harbor.npc.api.AffinityLevel;
import wiki.creeper.harbor.npc.api.AffinityService;
import wiki.creeper.harbor.npc.api.AffinitySource;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.api.event.AffinityChangedEvent;
import wiki.creeper.harbor.npc.api.event.AffinityLevelUpEvent;
import wiki.creeper.harbor.npc.api.event.GiftGivenEvent;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.content.ResidentDef;
import wiki.creeper.harbor.npc.data.AffinityState;
import wiki.creeper.harbor.npc.data.NpcData;
import wiki.creeper.harbor.npc.data.NpcRepository;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.AffinityMath;

/**
 * Affinity and gifts (docs 20 5.4). Values live in PlayerComponent<NpcData> and Core saves them
 * through the write-behind queue (not a currency). Main thread only.
 */
public final class AffinityManager implements AffinityService {

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;

    private final NpcManager npcs;
    private final DialogService dialogs;

    private final PlayerComponent<NpcData> component;
    private final GiftMenu giftMenu;
    private final GiftDelivery delivery;
    private final ResidentMemory memory;
    private final ResidentBook book;

    public AffinityManager(
            HarborApi api, Tasks tasks, NpcManager npcs, DialogService dialogs, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;

        this.npcs = npcs;
        this.dialogs = dialogs;

        this.memory = new ResidentMemory(api.flags(), log);
        this.delivery = new GiftDelivery(api, tasks, npcs, dialogs, this, log);
        this.giftMenu = new GiftMenu(api, this, delivery);
        this.component =
                new PlayerComponent<>(
                        "npc",
                        (c, uuid, season) ->
                                NpcRepository.load(
                                        c,
                                        uuid,
                                        season,
                                        api.time().gameDay(),
                                        balance().recentSize()),
                        (c, uuid, season, data) ->
                                NpcRepository.saveAffinity(c, uuid, season, data.affinity()));
        this.book = new ResidentBook(api, npcs, dialogs, this, memory);
    }

    public PlayerComponent<NpcData> component() {
        return component;
    }

    NpcBalance balance() {
        return new NpcBalance(api.content().snapshot().single(Balance.TYPE));
    }

    private Optional<NpcData> data(UUID player) {
        return api.players().get(player).map(hp -> hp.get(component));
    }

    // ------------------------------------------------------------------ queries

    @Override
    public int points(UUID player, NpcId npc) {
        return data(player).map(d -> d.affinity(npc).points()).orElse(0);
    }

    @Override
    public int level(UUID player, NpcId npc) {
        return levelInfo(player, npc).level();
    }

    @Override
    public AffinityLevel levelInfo(UUID player, NpcId npc) {
        return AffinityMath.levelFor(points(player, npc), levels(npc));
    }

    @Override
    public List<AffinityLevel> levels(NpcId npc) {
        return npcs.def(npc)
                .map(NpcDef::affinityLevels)
                .filter(l -> !l.isEmpty())
                .orElseGet(() -> balance().affinityLevels());
    }

    @Override
    public boolean hasUnlock(UUID player, NpcId npc, String unlock) {
        int points = points(player, npc);
        return levels(npc).stream()
                .anyMatch(l -> l.points() <= points && l.unlocks().contains(unlock));
    }

    @Override
    public int discountPercent(UUID player, NpcId npc) {
        return levelInfo(player, npc).discountPercent();
    }

    // ------------------------------------------------------------------ changes

    @Override
    public AffinityChange add(UUID player, NpcId npc, int delta, AffinitySource source) {
        Optional<? extends HarborPlayer> hp = api.players().get(player);
        if (hp.isEmpty() || npcs.def(npc).isEmpty()) {
            int p = points(player, npc);
            return AffinityChange.rejected(p, level(player, npc));
        }
        NpcData data = hp.get().get(component);
        AffinityState state = data.affinity(npc);
        return apply(
                hp.get(),
                data,
                npc,
                state,
                AffinityMath.apply(state.points(), delta) - state.points(),
                source);
    }

    /**
     * Replaces the state and fires events. state may already include updated gift/greeting dates.
     */
    private AffinityChange apply(
            HarborPlayer hp,
            NpcData data,
            NpcId npc,
            AffinityState state,
            int delta,
            AffinitySource source) {
        List<AffinityLevel> levels = levels(npc);
        int oldPoints = data.affinity(npc).points();
        int newPoints = AffinityMath.apply(state.points(), delta);
        int oldLevel = AffinityMath.levelFor(oldPoints, levels).level();
        int newLevel = AffinityMath.levelFor(newPoints, levels).level();
        hp.set(component, data.withAffinity(npc, state.withPoints(newPoints)));
        if (newPoints != oldPoints) {
            Bukkit.getPluginManager()
                    .callEvent(
                            new AffinityChangedEvent(hp.uuid(), npc, oldPoints, newPoints, source));
        }
        if (newPoints > oldPoints) {
            Player viewer = Bukkit.getPlayer(hp.uuid());
            if (viewer != null)
                ActivityFeed.offer(
                        viewer,
                        ActivityFeed.Entry.amount(
                                "호감도",
                                net.kyori.adventure.text.serializer.plain
                                        .PlainTextComponentSerializer.plainText()
                                        .serialize(npcs.displayName(viewer, npc)),
                                newPoints - oldPoints));
        }
        if (newLevel > oldLevel) {
            Bukkit.getPluginManager()
                    .callEvent(new AffinityLevelUpEvent(hp.uuid(), npc, oldLevel, newLevel));
            Player player = Bukkit.getPlayer(hp.uuid());
            if (player != null) {
                api.messages()
                        .send(
                                player,
                                profile(npc).isPresent()
                                        ? "resident.level_up"
                                        : "npc.affinity.level_up",
                                Placeholder.component("npc", npcs.displayName(player, npc)),
                                Placeholder.unparsed("level", levels.get(newLevel).name()));
            }
        }
        return new AffinityChange(true, oldPoints, newPoints, oldLevel, newLevel);
    }

    /** A second click or a reopened dialog can arrive before the flag cache is refreshed. */
    public boolean hasDialogFlag(UUID player, String flag) {
        if (api.flags().hasPlayer(player, flag)) return true;
        return data(player).stream()
                .flatMap(d -> d.affinity().values().stream())
                .flatMap(state -> state.dialogClaims().stream())
                .anyMatch(marker -> marker.flag().equals(flag));
    }

    /** Include the reward and both guards in a single quit, transfer or immediate snapshot. */
    public void grantDialogOnce(
            UUID player, NpcId npc, String flag, Optional<String> met, int delta) {
        if (api.players().frozen(player)
                || met.filter(key -> hasDialogFlag(player, key)).isPresent()) return;
        var found = api.players().get(player);
        if (found.isEmpty() || npcs.def(npc).isEmpty()) return;
        var hp = found.get();
        var claims = new LinkedHashSet<Marker>();
        boolean paid = hasDialogFlag(player, flag);
        if (!paid) claims.add(new Marker(Scope.SEASON, flag));
        // A legacy session can have a reward marker but no first-meeting marker.
        met.ifPresent(key -> claims.add(new Marker(Scope.PERM, key)));
        if (claims.isEmpty()) return;
        var data = hp.get(component);
        var state = data.affinity(npc).claimed(claims);
        apply(hp, data, npc, state, paid ? 0 : delta, AffinitySource.DIALOG);
        var saved = api.players().saveNow(player);
        api.players().holdSession(player, saved);
        var _ =
                saved.whenCompleteAsync(
                        (ignored, failure) -> {
                            if (!hp.equals(api.players().get(player).orElse(null))
                                    || api.players().frozen(player)) return;
                            if (failure != null) {
                                log.warn(
                                        "Dialog reward snapshot failed for {}; keeping the claim for retry",
                                        player,
                                        failure);
                                api.players().saveSoon(player);
                                return;
                            }
                            for (var marker : claims) api.flags().publishSaved(player, marker);
                            if (claims.stream()
                                    .anyMatch(m -> !api.flags().hasPlayer(player, m.flag())))
                                return;
                            var current = hp.get(component);
                            hp.set(
                                    component,
                                    current.withAffinity(
                                            npc, current.affinity(npc).published(claims)));
                        },
                        tasks.main());
    }

    /** First talk of the day (docs 20 5.4 step 3, proposed value +2). */
    public void greet(Player player, NpcDef def) {
        if (!def.greet() || api.players().frozen(player.getUniqueId())) {
            return;
        }
        HarborPlayer hp = api.players().get(player);
        NpcData data = hp.get(component);
        LocalDate today = api.time().gameDay();
        AffinityState state = data.affinity(def.id());
        if (state.greetedOn(today)) {
            return;
        }
        apply(
                hp,
                data,
                def.id(),
                state.greeted(today),
                balance().greetPoints(),
                AffinitySource.GREETING);
        api.players().saveSoon(player.getUniqueId());
    }

    // ------------------------------------------------------------------ gifts

    public HandoffBlocker pendingGifts() {
        return delivery;
    }

    public ResidentBook book() {
        return book;
    }

    public Optional<ResidentDef> profile(NpcId npc) {
        return api.content().snapshot().get(ResidentDef.TYPE, npc.id());
    }

    /** Opens the gift inventory. The choice is confirmed through normal NPC speech. */
    public ActionResult openGift(Player player, NpcId npc) {
        Optional<NpcDef> def = npcs.def(npc);
        if (delivery.busy(player)) return ActionResult.failMessage("resident.gift.pending");
        if (def.isEmpty()
                || api.players().frozen(player.getUniqueId())
                || !npcs.isNear(player, npc, balance().optionDistance())) {
            return ActionResult.CLOSE;
        }
        HarborPlayer hp = api.players().get(player);
        LocalDate today = api.time().gameDay();
        if (hp.get(component).affinity(npc).giftsOn(today) >= balance().giftsPerDay()) {
            return ActionResult.failMessage("npc.gift.already");
        }
        player.closeDialog();
        giftMenu.open(player, def.get());
        return ActionResult.HANDOFF;
    }

    net.kyori.adventure.text.Component displayName(Player player, NpcId npc) {
        return npcs.displayName(player, npc);
    }

    int giftsLeft(Player player, NpcDef def, LocalDate today) {
        HarborPlayer hp = api.players().get(player);
        return Math.max(
                0, balance().giftsPerDay() - hp.get(component).affinity(def.id()).giftsOn(today));
    }

    /** Affinity base points this NPC gives for the item (gifts table, else gift_default). */
    int baseFor(NpcDef def, HarborItem item) {
        return tastes(def).getOrDefault(idOf(item), balance().giftDefault());
    }

    GiftReaction reactionFor(int base) {
        NpcBalance b = balance();
        return AffinityMath.reaction(base, b.reactionLove(), b.reactionLike());
    }

    Map<HarborId, Integer> tastes(NpcDef def) {
        return profile(def.id()).map(r -> r.tastes(def)).orElse(def.gifts());
    }

    Optional<GiftReaction> knownReaction(Player player, NpcDef def, HarborItem item) {
        if (!memory.knows(player.getUniqueId(), def.id(), idOf(item))) return Optional.empty();
        return Optional.of(reactionFor(baseFor(def, item)));
    }

    Optional<HarborItem> giftItem(NpcDef def, ItemStack stack) {
        if (stack.isEmpty() || ItemProtection.locked(stack)) return Optional.empty();
        var content = api.content().snapshot();
        return api.items()
                .read(stack)
                .filter(
                        item -> {
                            if (GiftPolicy.allows(item, content, Set.of())) return true;
                            // Share the explicit bait allow-list across residents. A bait appearing
                            // in just
                            // one resident's inventory would otherwise reveal their preference.
                            HarborId id = idOf(item);
                            if (!GiftPolicy.allows(item, content, Set.of(id))) return false;
                            return def.gifts().containsKey(id)
                                    || content.all(ResidentDef.TYPE).values().stream()
                                            .anyMatch(r -> r.gifts().containsKey(id))
                                    || content.all(NpcDef.TYPE).values().stream()
                                            .anyMatch(r -> r.gifts().containsKey(id));
                        });
    }

    private static HarborId idOf(HarborItem item) {
        return switch (item) {
            case HarborItem.Plain p -> p.id().id();
            case HarborItem.Fish f -> f.species().id();
        };
    }

    /** The item has already been consumed and, for unique fish, accepted by the ledger. */
    void reward(Player player, NpcDef def, HarborItem item, LocalDate today) {
        HarborPlayer hp = api.players().get(player);
        NpcData data = hp.get(component);
        int stars = item instanceof HarborItem.Fish fish ? fish.quality().stars() : 0;
        int base = baseFor(def, item);
        int points = AffinityMath.giftPoints(base, stars, balance().giftQualityBonus());
        var reaction = reactionFor(base);
        var id = idOf(item);
        memory.discover(hp.uuid(), def.id(), id);
        var change =
                apply(
                        hp,
                        data,
                        def.id(),
                        data.affinity(def.id()).gifted(today),
                        points,
                        AffinitySource.GIFT);
        int delta = change.newPoints() - change.oldPoints();
        Bukkit.getPluginManager()
                .callEvent(new GiftGivenEvent(player, def.id(), id, reaction, delta));
        String line =
                profile(def.id())
                        .map(r -> r.lines() + ".reaction." + reaction.key())
                        .orElseGet(
                                () ->
                                        def.giftLines()
                                                .getOrDefault(
                                                        reaction,
                                                        "npc.gift.reaction." + reaction.key()));
        var msg = api.messages();
        var reply = msg.get(line, Placeholder.unparsed("player", player.getName()));
        var result =
                msg.get(
                        "resident.gift.result",
                        Placeholder.component(
                                "reaction", msg.get("resident.taste." + reaction.key())),
                        Placeholder.unparsed("points", (delta > 0 ? "+" : "") + delta));
        dialogs.present(
                player,
                def.id(),
                new Speech(
                        null,
                        null,
                        List.of(reply, result),
                        List.of(
                                SpeechChoice.of(msg.get("resident.book")),
                                SpeechChoice.of(msg.get("resident.back_talk")))),
                choice -> {
                    if (choice == 0) book.profile(player, def.id());
                    if (choice == 1) dialogs.open(player, def.id());
                });
    }

    /** /harbor npc affinity set. */
    public AffinityChange set(UUID player, NpcId npc, int value) {
        return add(player, npc, Math.max(0, value) - points(player, npc), AffinitySource.ADMIN);
    }
}
