package wiki.creeper.harbor.npc.affinity;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.item.FishLedger;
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
    private final NpcManager npcs;
    private final DialogService dialogs;
    private final Logger log;
    private final PlayerComponent<NpcData> component;
    private final GiftMenu giftMenu;

    public AffinityManager(
            HarborApi api, Tasks tasks, NpcManager npcs, DialogService dialogs, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.npcs = npcs;
        this.dialogs = dialogs;
        this.log = log;
        this.giftMenu = new GiftMenu(api, this);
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
                                "npc.affinity.level_up",
                                Placeholder.component("npc", npcs.displayName(player, npc)),
                                Placeholder.unparsed("level", levels.get(newLevel).name()));
            }
        }
        return new AffinityChange(true, oldPoints, newPoints, oldLevel, newLevel);
    }

    /** First talk of the day (docs 20 5.4 step 3, proposed value +2). */
    public void greet(Player player, NpcDef def) {
        if (!def.greet()) {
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
    }

    // ------------------------------------------------------------------ gifts

    /**
     * Dialog action gift:open: opens the gift chest (inventory items with the NPC's expected
     * reaction); a click gifts one of that item (docs 20 5.4 gift steps 1-4).
     */
    public ActionResult openGift(Player player, NpcId npc) {
        Optional<NpcDef> def = npcs.def(npc);
        if (def.isEmpty()) {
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
        return def.gifts().getOrDefault(idOf(item), balance().giftDefault());
    }

    GiftReaction reactionFor(int base) {
        NpcBalance b = balance();
        return AffinityMath.reaction(base, b.reactionLove(), b.reactionLike());
    }

    Optional<HarborItem> giftItem(NpcDef def, ItemStack stack) {
        return api.items()
                .read(stack)
                .filter(
                        item ->
                                GiftPolicy.allows(
                                        item, api.content().snapshot(), def.gifts().keySet()));
    }

    void giftFromSlot(Player player, NpcDef def, int slot, HarborItem item) {
        ItemStack stack = player.getInventory().getItem(slot);
        if (stack == null || giftItem(def, stack).filter(item::equals).isEmpty()) {
            api.messages().send(player, "npc.gift.changed");
            return;
        }
        if (item instanceof HarborItem.Fish fish && fish.uid() != null) {
            // Items with a unique ID go through a confirmation Dialog
            player.closeInventory();
            var message =
                    api.messages()
                            .get(
                                    "npc.gift.confirm_unique",
                                    Placeholder.component("item", stack.effectiveName()));
            dialogs.present(
                    player,
                    def.id(),
                    new Speech(
                            null,
                            null,
                            List.of(message),
                            List.of(
                                    SpeechChoice.of(api.messages().get("npc.gift.confirm_yes")),
                                    SpeechChoice.of(api.messages().get("npc.gift.confirm_no")))),
                    choice -> {
                        if (choice == 0) give(player, def, item, slot);
                    });
            return;
        }
        player.closeInventory();
        give(player, def, item, slot);
    }

    private static HarborId idOf(HarborItem item) {
        return switch (item) {
            case HarborItem.Plain p -> p.id().id();
            case HarborItem.Fish f -> f.species().id();
        };
    }

    /**
     * Step 4: on the main thread, remove the item immediately, apply affinity in memory, then show
     * the reaction line.
     */
    private void give(Player player, NpcDef def, HarborItem item, int slot) {
        if (!player.isOnline()) {
            return;
        }
        HarborPlayer hp = api.players().get(player);
        LocalDate today = api.time().gameDay();
        NpcBalance balance = balance();
        NpcData data = hp.get(component);
        AffinityState state = data.affinity(def.id());
        if (state.giftsOn(today) >= balance.giftsPerDay()) {
            api.messages().send(player, "npc.gift.already");
            return;
        }
        ItemStack held = player.getInventory().getItem(slot);
        // Confirmation can outlive the menu, its slot contents and the NPC configuration.
        NpcDef current = npcs.def(def.id()).orElse(null);
        if (current == null
                || held == null
                || giftItem(current, held).filter(item::equals).isEmpty()) {
            api.messages().send(player, "npc.gift.changed");
            return;
        }
        HarborId id = idOf(item);
        int base = baseFor(current, item);
        int stars = item instanceof HarborItem.Fish fish ? fish.quality().stars() : 0;
        UUID uid = item instanceof HarborItem.Fish fish ? fish.uid() : null;
        held.setAmount(held.getAmount() - 1);
        player.getInventory().setItem(slot, held.getAmount() <= 0 ? null : held);
        if (uid != null) {
            // The ledger becomes GIFTED right away, so also save the inventory without the gifted
            // item soon. If the server
            // crashes, the GIFTED item comes back and is judged a copy (cannot be sold or
            // auctioned)
            api.players().saveSoon(player.getUniqueId());
            // Grant affinity only if the ledger state change succeeds. A failure (already GIFTED ·
            // SOLD,
            // etc.) means a duplicated item: previously the state was only logged and affinity was
            // granted
            // anyway, so a duplicated 5-star fish could earn max affinity every day
            var _ =
                    api.database()
                            .async(
                                    c ->
                                            FishLedger.transition(
                                                    c,
                                                    uid,
                                                    FishLedger.State.ACTIVE,
                                                    FishLedger.State.GIFTED))
                            .handleAsync(
                                    (ok, ex) -> {
                                        if (ex != null || !Boolean.TRUE.equals(ok)) {
                                            log.warn(
                                                    "선물한 고유 ID 아이템 {}의 장부 상태가 ACTIVE가 아닙니다 (복사 의심, {})",
                                                    uid,
                                                    player.getName());
                                            if (player.isOnline()) {
                                                api.messages().send(player, "npc.gift.invalid");
                                            }
                                        } else if (player.isOnline()) {
                                            reward(player, current, id, stars, base);
                                        }
                                        return null;
                                    },
                                    tasks.main());
            return;
        }
        reward(player, current, id, stars, base);
    }

    /**
     * Gift reaction: applies affinity · event · dialog line (main thread). Re-reads current data (a
     * unique-ID gift arrives after the ledger check).
     */
    private void reward(Player player, NpcDef def, @Nullable HarborId id, int stars, int base) {
        HarborPlayer hp = api.players().get(player);
        LocalDate today = api.time().gameDay();
        NpcBalance balance = balance();
        NpcData data = hp.get(component);
        AffinityState state = data.affinity(def.id());
        int points = AffinityMath.giftPoints(base, stars, balance.giftQualityBonus());
        GiftReaction reaction =
                AffinityMath.reaction(base, balance.reactionLove(), balance.reactionLike());
        apply(hp, data, def.id(), state.gifted(today), points, AffinitySource.GIFT);
        Bukkit.getPluginManager()
                .callEvent(new GiftGivenEvent(player, def.id(), id, reaction, points));
        String line = def.giftLines().getOrDefault(reaction, "npc.gift.reaction." + reaction.key());
        var reply = api.messages().get(line, Placeholder.unparsed("player", player.getName()));
        var pointsLine =
                api.messages()
                        .get(
                                "npc.gift.result",
                                Placeholder.unparsed("points", (points >= 0 ? "+" : "") + points));
        dialogs.present(
                player,
                def.id(),
                new Speech(
                        null,
                        null,
                        List.of(
                                reply.append(net.kyori.adventure.text.Component.newline())
                                        .append(pointsLine)),
                        List.of()),
                ignored -> {});
    }

    /** /harbor npc affinity set. */
    public AffinityChange set(UUID player, NpcId npc, int value) {
        return add(player, npc, Math.max(0, value) - points(player, npc), AffinitySource.ADMIN);
    }
}
