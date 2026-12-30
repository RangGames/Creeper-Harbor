package wiki.creeper.harbor.collection.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.api.AquariumDelivery;
import wiki.creeper.harbor.collection.api.AquariumService;
import wiki.creeper.harbor.collection.api.event.AquariumDonatedEvent;
import wiki.creeper.harbor.collection.aquarium.AquariumTanks;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Harbor aquarium (docs 20 4.4). Stages and the climax condition are judged by donation rate, not
 * points, so mass-donating one species cannot push them forward.
 *
 * <ul>
 *   <li>Donation paths: one held fish (/수족관 기부), the donation box GUI (Iseul dialog
 *       aquarium:donate), Quest collection requests ({@link #donateItems}).
 *   <li>Multiple fish in one transaction: insert aquarium_donation rows, INSERT IGNORE
 *       aquarium_species, increment aquarium_state, unique ID ledger ACTIVE -> DONATED. On failure
 *       everything is given back, via the mailbox when offline or the inventory is full (0.1).
 *   <li>Server moves are delayed up to 4 seconds while donating (Core HandoffBlocker).
 *   <li>Tank visuals and structures are in {@link AquariumTanks}.
 * </ul>
 */
public final class AquariumManager implements AquariumService, AquariumDelivery, Listener {

    /** Cross-server sync (harbor:collection, proposed). */
    public record AquariumUpdated(int season, int species, int stage) {}

    static final Channel<AquariumUpdated> UPDATES =
            new Channel<>("harbor:collection", AquariumUpdated.class);

    static final String RETURN_SOURCE = "aquarium_return";

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final ItemReturns returns;
    private final AquariumTanks tanks;
    private final wiki.creeper.harbor.collection.aquarium.AquariumMusic music;
    private final AquariumDonationFlow flow;
    private final Map<UUID, CompletableFuture<?>> busy = new ConcurrentHashMap<>();
    private final AquariumProgress progress;
    private boolean viewOnly;

    /** One fish to donate. */
    record Candidate(HarborItem.Fish item, FishDef fish, boolean counted) {}

    record Plan(List<Candidate> fish, List<ItemStack> accepted, List<ItemStack> rejected) {}

    public AquariumManager(HarborApi api, Tasks tasks, Logger log, ItemReturns returns) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.returns = returns;
        this.tanks = new AquariumTanks(api, tasks, log);
        this.progress = new AquariumProgress(api, tasks, log, tanks);
        this.music =
                new wiki.creeper.harbor.collection.aquarium.AquariumMusic(
                        api,
                        tasks,
                        org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(
                                AquariumManager.class));
        this.flow = new AquariumDonationFlow(this, api, tasks, returns);
    }

    /**
     * Lobby (proposed): the progress screen only. The state is read and kept in step with the main
     * server, but there are no tanks or music in this world and nothing can be donated.
     */
    public void startViewOnly() {
        viewOnly = true;
        start();
    }

    /** Whether this server only shows the aquarium (donations are made on the main server). */
    public boolean viewOnly() {
        return viewOnly;
    }

    /** Tells the player a donation needs the main server. True if this server is view-only. */
    private boolean refuse(Player player) {
        if (viewOnly) {
            api.messages().send(player, "collection.main_only");
        }
        return viewOnly;
    }

    public void start() {
        progress.start(viewOnly);
        if (!viewOnly) {
            tanks.start();
            music.start();
        }
    }

    /**
     * Shutdown: gives back items in open donation boxes or awaiting confirmation and removes the
     * tank rigs.
     */
    public void stop() {
        progress.stop();
        flow.stop();
        tanks.stop();
        music.stop();
    }

    public void refresh() {
        progress.refresh(false);
    }

    AquariumRules rules() {
        return api.content().snapshot().single(AquariumRules.TYPE);
    }

    static boolean donatableFish(FishDef f, int season) {
        return f.season() <= season && f.grade() != Grade.MYTHIC && !f.releaseOnly();
    }

    @Override
    public Status status() {
        return progress.status();
    }

    /** The next stage (shown by /수족관). */
    public Optional<AquariumRules.Stage> nextStage(Status status) {
        return rules().next(status.stage());
    }

    /**
     * Whether this species is donated for the first time this season (by the memory cache, for the
     * confirmation screen; points are judged again inside the transaction).
     */
    boolean firstSpecies(FishId fish) {
        return !donatedSpecies().contains(fish);
    }

    /** Server move delay (Core HandoffBlocker): until the donation transaction finishes. */
    public HandoffBlocker handoffBlocker() {
        return (player, destination) -> {
            // While the donation box is open or awaiting confirmation the items are outside the
            // inventory (box or pending list). A snapshot would miss them, and items given back
            // after the snapshot are not saved, so block the move
            if (flow.holding(player)) {
                return new HandoffBlocker.Deny("busy");
            }
            CompletableFuture<?> f = busy.get(player.getUniqueId());
            return f == null || f.isDone() ? HandoffBlocker.ALLOW : new HandoffBlocker.Delay(f);
        };
    }

    // ------------------------------------------------------------------ one held fish

    @Override
    public CompletableFuture<Boolean> donateHeld(Player player) {
        return donateSlot(
                player,
                player.getInventory().getHeldItemSlot(),
                "hand",
                "collection.aquarium.changed",
                () -> {});
    }

    /**
     * Donates one fish from an inventory slot after a confirmation screen; see {@link
     * AquariumDonationFlow#donateSlot}.
     *
     * @param changedKey message key for when the slot changed
     */
    CompletableFuture<Boolean> donateSlot(
            Player player, int slot, String source, String changedKey, Runnable declined) {
        if (refuse(player)) {
            return CompletableFuture.completedFuture(false);
        }
        return flow.donateSlot(player, slot, source, changedKey, declined);
    }

    AquariumProgress.Participation participation() {
        return progress.participation();
    }

    /** Species donated this season (memory cache, progress screen). */
    Set<FishId> donatedSpecies() {
        return progress.donated();
    }

    // ------------------------------------------------------------------ donation box

    /**
     * For auto-save (Core ItemCustody): items put in an open donation box and items awaiting the
     * donation confirmation.
     */
    public List<ItemStack> held(Player player) {
        return flow.held(player);
    }

    @Override
    public void openDonationBox(Player player) {
        if (refuse(player)) {
            return;
        }
        flow.open(player);
    }

    @EventHandler
    public void onBoxClose(InventoryCloseEvent event) {
        flow.onClose(event);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        flow.onQuit(event);
    }

    // ------------------------------------------------------------------ donating multiple fish

    boolean available(Player player) {
        return !viewOnly
                && player.isOnline()
                && !player.isDead()
                && !api.players().frozen(player.getUniqueId())
                && api.players().get(player.getUniqueId()).isPresent();
    }

    /** Identical eligibility for the progress menu, held item, donation box and requests. */
    Optional<FishDef> eligible(@Nullable ItemStack stack) {
        if (stack == null) return Optional.empty();
        return fishOf(stack).flatMap(item -> eligible(stack, item));
    }

    private Optional<FishDef> eligible(ItemStack stack, HarborItem.Fish item) {
        if (item.yoonseul()
                || ItemProtection.locked(stack)
                || (item.uid() != null && stack.getAmount() != 1)) return Optional.empty();
        return api.content()
                .snapshot()
                .get(FishDef.TYPE, item.species().id())
                .filter(fish -> donatableFish(fish, api.infra().season().value()));
    }

    private static List<AquariumTx.Specimen> freeze(List<Candidate> candidates) {
        return candidates.stream()
                .map(
                        c ->
                                new AquariumTx.Specimen(
                                        c.fish().id(),
                                        c.fish().grade(),
                                        c.item().quality(),
                                        c.item().sizeCm(),
                                        c.item().uid()))
                .toList();
    }

    @Override
    public Batch prepareDelivery(Player player, List<ItemStack> items) {
        if (!available(player)) throw new IllegalStateException("Aquarium unavailable");
        var plan = plan(player, items);
        var fish = freeze(plan.fish());
        if (fish.isEmpty() || !plan.rejected().isEmpty())
            throw new IllegalArgumentException("Invalid aquarium delivery");
        var donor = player.getUniqueId();
        var season = api.players().get(player).season();
        var rules = rules();
        return c -> {
            var points = AquariumTx.record(c, season, donor, fish, rules, false);
            return () -> accepted(donor, season, fish, points);
        };
    }

    @Override
    public CompletableFuture<DonationResult> donateItems(
            Player player, List<ItemStack> items, String source) {
        UUID uuid = player.getUniqueId();
        if (!available(player) || busy.containsKey(uuid)) {
            returns.giveBack(uuid, items, RETURN_SOURCE);
            if (player.isOnline())
                api.messages()
                        .send(
                                player,
                                viewOnly ? "collection.main_only" : "collection.aquarium.busy");
            return CompletableFuture.completedFuture(
                    new DonationResult(0, 0, countOf(items), false));
        }
        Plan plan = plan(player, items);
        List<ItemStack> giveBack = plan.rejected();
        List<Candidate> list = plan.fish();
        // Return ineligible items before launching SQL, so they never become part of the transfer.
        returns.giveBack(uuid, giveBack, RETURN_SOURCE);
        if (list.isEmpty()) {
            return CompletableFuture.completedFuture(
                    new DonationResult(0, 0, countOf(giveBack), false));
        }
        SeasonId season = api.players().get(player).season();
        AquariumRules rules = rules();
        var fish = freeze(list);
        var work =
                api.database()
                        .async(
                                c ->
                                        AquariumTx.record(
                                                c,
                                                season,
                                                uuid,
                                                fish,
                                                rules,
                                                source.startsWith("quest:")));
        var result =
                work.handleAsync(
                        (points, error) -> {
                            if (error != null || points == null) {
                                log.warn(
                                        "수족관 기부 실패, 아이템을 돌려줍니다: {} {}",
                                        source,
                                        String.valueOf(error));
                                returns.giveBack(uuid, plan.accepted(), RETURN_SOURCE);
                                api.players().saveSoon(uuid);
                                if (player.isOnline())
                                    api.messages().send(player, "collection.aquarium.failed");
                                return new DonationResult(0, 0, countOf(items), true);
                            }
                            api.players().saveSoon(uuid);
                            accepted(uuid, season, fish, points);
                            int total = java.util.Arrays.stream(points).sum();
                            if (player.isOnline()) {
                                if (list.size() == 1) {
                                    api.messages()
                                            .send(
                                                    player,
                                                    "collection.aquarium.donated",
                                                    Placeholder.unparsed(
                                                            "name", list.getFirst().fish().name()),
                                                    Placeholder.unparsed(
                                                            "points", String.valueOf(total)));
                                } else {
                                    api.messages()
                                            .send(
                                                    player,
                                                    "collection.aquarium.donated_many",
                                                    Placeholder.unparsed(
                                                            "count", String.valueOf(list.size())),
                                                    Placeholder.unparsed(
                                                            "points", String.valueOf(total)));
                                }
                            }
                            return new DonationResult(list.size(), total, countOf(giveBack), false);
                        },
                        tasks.main());
        busy.put(uuid, result);
        api.players().holdSession(uuid, result);
        return result.whenComplete((v, ex) -> busy.remove(uuid, result));
    }

    private void accepted(
            UUID uuid, SeasonId season, List<AquariumTx.Specimen> fish, int[] points) {
        if (!api.infra().season().equals(season)) return;
        progress.note(fish);
        Optional<HarborPlayer> hp = api.players().get(uuid).filter(p -> season.equals(p.season()));
        hp.ifPresent(
                p -> {
                    var data = p.get(CollectionManager.COMPONENT);
                    Map<FishId, Integer> counts = new HashMap<>(data.donations());
                    for (var item : fish) counts.merge(item.fish(), 1, Integer::sum);
                    p.set(
                            CollectionManager.COMPONENT,
                            new wiki.creeper.harbor.collection.data.CollectionData(
                                    data.total(), data.season(), data.hints(), counts));
                });
        for (int i = 0; i < fish.size(); i++) {
            var item = fish.get(i);
            Bukkit.getPluginManager()
                    .callEvent(
                            new AquariumDonatedEvent(
                                    uuid, item.fish(), item.grade(), item.quality(), points[i]));
        }
    }

    /** The point limit counts individual fish. Keep the original stacks intact for a refund. */
    Plan plan(Player player, List<ItemStack> items) {
        List<ItemStack> accepted = new ArrayList<>();
        List<ItemStack> rejected = new ArrayList<>();
        HarborPlayer hp = api.players().get(player);
        Map<FishId, Integer> counts =
                new HashMap<>(hp.get(CollectionManager.COMPONENT).donations());
        int cap = rules().perPlayerSpeciesCap();
        List<Candidate> result = new ArrayList<>();
        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Optional<HarborItem.Fish> item = fishOf(stack);
            Optional<FishDef> fish = item.flatMap(value -> eligible(stack, value));
            if (item.isEmpty() || fish.isEmpty()) {
                rejected.add(stack);
                continue;
            }
            accepted.add(stack);
            for (int n = 0; n < stack.getAmount(); n++) {
                int already = counts.merge(fish.get().id(), 1, Integer::sum) - 1;
                result.add(new Candidate(item.get(), fish.get(), already < cap));
            }
        }
        return new Plan(result, accepted, rejected);
    }

    Optional<HarborItem.Fish> fishOf(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        return api.items()
                .read(stack)
                .filter(i -> i instanceof HarborItem.Fish)
                .map(i -> (HarborItem.Fish) i);
    }

    private static int countOf(List<ItemStack> items) {
        return items.stream().mapToInt(ItemStack::getAmount).sum();
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        if (!viewOnly) tanks.reload();
        refresh();
    }

    public CompletableFuture<Void> recount() {
        return progress.recount();
    }

    public CompletableFuture<Boolean> forceStage(int stage) {
        return progress.force(stage);
    }
}
