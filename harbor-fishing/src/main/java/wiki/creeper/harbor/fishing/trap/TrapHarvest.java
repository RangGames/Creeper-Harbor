package wiki.creeper.harbor.fishing.trap;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.api.TrapAction;
import wiki.creeper.harbor.fishing.api.event.TrapHarvestEvent;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.session.FishingManager;

/**
 * Trap GUI actions. Prepare items on the main thread, commit their mail with the trap mutation, and
 * use Core's inventory receipts for online delivery. No world drops or second copies.
 */
final class TrapHarvest {

    private static final String SOURCE_TRAP = "trap";

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final FishingManager fishing;
    private final TrapManager traps;
    private final TrapBlocks blocks;
    private final TrapMenu menu;
    private final NamespacedKey sourceKey;
    private final Set<UUID> settling = new HashSet<>();

    private record Award(List<TrapPayout.Letter> letters, List<HarborItem.Fish> fish) {}

    TrapHarvest(
            Plugin plugin,
            HarborApi api,
            Tasks tasks,
            Logger log,
            FishingManager fishing,
            TrapManager traps,
            TrapBlocks blocks,
            TrapMenu menu) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.fishing = fishing;
        this.traps = traps;
        this.blocks = blocks;
        this.menu = menu;
        this.sourceKey = new NamespacedKey(plugin, "source");
    }

    boolean isTrapCatch(ItemStack stack) {
        return SOURCE_TRAP.equals(
                stack.getPersistentDataContainer().get(sourceKey, PersistentDataType.STRING));
    }

    /** Only the current, writable session may change the live inventory or its menu. */
    @SuppressWarnings("ReferenceEquality")
    private boolean active(Player player) {
        UUID owner = player.getUniqueId();
        return player.isOnline()
                && player == Bukkit.getPlayer(owner)
                && !player.isDead()
                && api.players().get(owner).isPresent()
                && !api.players().frozen(owner);
    }

    private boolean ready(Player player, TrapRow row) {
        return active(player)
                && player.getUniqueId().equals(row.owner())
                && row.season() == traps.season()
                && !settling.contains(row.owner());
    }

    private static @Nullable Menu currentMenu(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu shown
                ? shown
                : null;
    }

    private TrapAction failed(Player player, TrapRow row) {
        if (active(player)) api.messages().send(player, "fishing.trap.failed");
        return TrapAction.of(TrapAction.Outcome.FAILED, row.id());
    }

    private static TrapPayout.Letter letter(
            MailService mail, UUID owner, ItemStack stack, String ref) {
        return new TrapPayout.Letter(ref, mail.sendItemInTx(owner, stack, TrapPayout.SOURCE, ref));
    }

    CompletableFuture<TrapAction> harvest(
            Player player, TrapRow row, List<TrapCatch> entries, boolean menu) {
        if (!ready(player, row)) {
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.FAILED, row.id()));
        }
        int free = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (s == null || s.isEmpty()) free++;
        }
        if (free == 0) {
            api.messages().send(player, "fishing.trap.full");
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.INVENTORY_FULL, row.id()));
        }
        var owner = api.players().get(player).ref();
        try {
            var mail = api.mail().orElseThrow();
            Map<TrapCatch, TrapPayout.Letter> letters = new HashMap<>();
            Map<TrapCatch, HarborItem.Fish> fish = new HashMap<>();
            for (var entry : TrapPayout.select(entries, free, e -> savedFish(e).isPresent())) {
                ItemStack stack = createCatch(owner, entry);
                if (stack == null
                        || !(api.items().read(stack).orElse(null)
                                instanceof HarborItem.Fish caught)) {
                    throw new IllegalStateException("Invalid catch " + entry.uid());
                }
                letters.put(
                        entry,
                        letter(mail, row.owner(), stack, TrapPayout.fishRef(row.id(), entry)));
                fish.put(entry, caught);
            }
            if (letters.isEmpty()) {
                return CompletableFuture.completedFuture(
                        TrapAction.of(TrapAction.Outcome.EMPTY, row.id()));
            }
            Instant now = Instant.now();
            return settle(
                    player,
                    row,
                    menu,
                    false,
                    mail,
                    api.database()
                            .async(
                                    c -> {
                                        var taken =
                                                TrapPayout.harvest(
                                                        c, row.id(), row.owner(), letters, now);
                                        return new Award(
                                                taken.stream().map(letters::get).toList(),
                                                taken.stream().map(fish::get).toList());
                                    }));
        } catch (RuntimeException error) {
            log.warn("통발 수확 준비 실패 ({})", row.id(), error);
            return CompletableFuture.completedFuture(failed(player, row));
        }
    }

    /** The transfer barrier covers the transaction. After commit the mailbox owns every item. */
    private CompletableFuture<TrapAction> settle(
            Player player,
            TrapRow row,
            boolean menu,
            boolean remove,
            MailService mail,
            CompletableFuture<Award> work) {
        UUID owner = row.owner();
        Menu screen = menu ? currentMenu(player) : null;
        settling.add(owner);
        return traps.track(
                owner,
                work.handleAsync(
                        (award, error) -> {
                            if (error != null || award == null || award.letters().isEmpty()) {
                                settling.remove(owner);
                                if (error != null) log.warn("통발 정산 실패 ({})", row.id(), error);
                                if (screen != null) reopen(player, row.id(), screen);
                                if (error == null && !remove) {
                                    return TrapAction.of(TrapAction.Outcome.EMPTY, row.id());
                                }
                                return failed(player, row);
                            }
                            var _ =
                                    TrapPayout.deliver(
                                                    award.letters(),
                                                    ref ->
                                                            active(player)
                                                                    ? mail.autoClaimItem(
                                                                            player,
                                                                            TrapPayout.SOURCE,
                                                                            ref)
                                                                    : CompletableFuture
                                                                            .completedFuture(false),
                                                    tasks.main())
                                            .whenCompleteAsync(
                                                    (all, problem) -> {
                                                        settling.remove(owner);
                                                        if (problem != null)
                                                            log.warn(
                                                                    "통발 보상 우편 대기 ({})",
                                                                    row.id(),
                                                                    problem);
                                                        if (!Boolean.TRUE.equals(all))
                                                            mail.notifyArrived(owner);
                                                    },
                                                    tasks.main());
                            if (remove) {
                                blocks.demolish(row.world(), row.x(), row.y(), row.z(), row.id());
                                if (active(player)) {
                                    if (screen != null && screen.showing(player))
                                        player.closeInventory();
                                    api.messages().send(player, "fishing.trap.removed");
                                }
                                return new TrapAction(TrapAction.Outcome.OK, row.id(), row.bait());
                            }
                            if (active(player)) {
                                announce(player, row, award.fish());
                                if (screen != null) reopen(player, row.id(), screen);
                            }
                            return new TrapAction(
                                    TrapAction.Outcome.OK, row.id(), award.fish().size());
                        },
                        tasks.main()));
    }

    private void announce(Player player, TrapRow row, List<HarborItem.Fish> fish) {
        api.service(wiki.creeper.harbor.jobs.api.JobsService.class)
                .ifPresent(
                        jobs ->
                                jobs.practice(
                                        row.owner(),
                                        wiki.creeper.harbor.jobs.api.Practice.PRODUCTION,
                                        fish.size()));
        api.messages()
                .send(
                        player,
                        "fishing.trap.harvested",
                        Placeholder.unparsed("count", String.valueOf(fish.size())));
        Bukkit.getPluginManager()
                .callEvent(new TrapHarvestEvent(player, row.id(), row.region(), fish));
    }

    /**
     * Trap entry → species item (marked with the trap source). Preserve catches earned before a
     * catalog change.
     */
    @Nullable ItemStack createCatch(Player owner, TrapCatch entry) {
        return createCatch(api.players().get(owner).ref(), entry);
    }

    @Nullable ItemStack createCatch(
            wiki.creeper.harbor.common.model.PlayerRef owner, TrapCatch entry) {
        Optional<FishDef> def = savedFish(entry);
        if (def.isEmpty()) {
            return null;
        }
        ItemStack stack =
                api.items()
                        .createFish(
                                def.get(),
                                entry.size(),
                                Quality.of(Math.clamp(entry.quality(), Quality.MIN, Quality.MAX)),
                                owner,
                                Instant.ofEpochMilli(entry.caughtAt()));
        stack.editPersistentDataContainer(
                pdc -> pdc.set(sourceKey, PersistentDataType.STRING, SOURCE_TRAP));
        return stack;
    }

    private Optional<FishDef> savedFish(TrapCatch entry) {
        try {
            return api.content().snapshot().savedCatch(FishId.parse(entry.fish()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    void reopen(Player player, long id) {
        if (!active(player)) return;
        Menu shown = currentMenu(player);
        if (shown != null) reopen(player, id, shown);
    }

    private void reopen(Player player, long id, Menu shown) {
        if (!active(player) || !shown.showing(player)) return;
        var _ =
                api.database()
                        .async(c -> TrapRepository.byId(c, id, false))
                        .whenCompleteAsync(
                                (row, error) -> {
                                    if (!active(player) || !shown.showing(player)) return;
                                    if (error == null && row.isPresent()) {
                                        menu.open(player, row.get());
                                    } else {
                                        player.closeInventory();
                                    }
                                },
                                tasks.main());
    }

    /** Puts bait from the inventory into the trap (excluding bait with uses and legendary bait). */
    CompletableFuture<TrapAction> addBait(Player player, TrapRow row, boolean menu) {
        if (!active(player)) {
            // Offline calculations can finish after a quit or a transfer snapshot.
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.FAILED, row.id()));
        }
        FishingBalance b = traps.balance();
        int room = b.trapBaitCapacity() - row.bait();
        if (room <= 0) {
            api.messages().send(player, "fishing.trap.bait_full");
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.BAIT_FULL, row.id()));
        }
        int taken = 0;
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (ItemStack stack : contents) {
            if (taken >= room || stack == null || stack.isEmpty() || ItemProtection.locked(stack)) {
                continue;
            }
            Optional<ItemDef> def = traps.fishingItem(stack);
            if (def.isEmpty()
                    || def.get().type() != ItemDef.Type.BAIT
                    || def.get().stats().getOrDefault("legend_only", 0.0) > 0
                    || def.get().stats().getOrDefault("uses", 0.0) > 1) {
                continue;
            }
            int n = Math.min(room - taken, stack.getAmount());
            stack.setAmount(stack.getAmount() - n);
            taken += n;
        }
        if (taken == 0) {
            api.messages().send(player, "fishing.trap.no_bait");
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.NO_BAIT, row.id()));
        }
        int amount = taken;
        Menu shown = menu ? currentMenu(player) : null;
        UUID uuid = player.getUniqueId();
        return traps.track(
                uuid,
                api.database()
                        .async(
                                c ->
                                        TrapRepository.addBait(
                                                c, row.id(), uuid, amount, b.trapBaitCapacity()))
                        .handleAsync(
                                (ok, error) -> {
                                    if (error != null || !Boolean.TRUE.equals(ok)) {
                                        refundBait(player, amount);
                                        api.messages().send(player, "fishing.trap.failed");
                                        return TrapAction.of(TrapAction.Outcome.FAILED, row.id());
                                    }
                                    api.messages()
                                            .send(
                                                    player,
                                                    "fishing.trap.bait_added",
                                                    Placeholder.unparsed(
                                                            "count", String.valueOf(amount)));
                                    if (shown != null) reopen(player, row.id(), shown);
                                    if (!api.flags()
                                            .hasPlayer(player.getUniqueId(), "journey/baited")) {
                                        var _ =
                                                api.flags()
                                                        .setPlayer(
                                                                player.getUniqueId(),
                                                                wiki.creeper.harbor.core.api
                                                                        .FlagService.Scope.SEASON,
                                                                "journey/baited");
                                    }
                                    return new TrapAction(TrapAction.Outcome.OK, row.id(), amount);
                                },
                                tasks.main()));
    }

    /**
     * Bait refund (which bait was used is not recorded, so the default bait
     * fishing.trap.refund_bait_item, proposed value).
     */
    private void refundBait(Player player, int amount) {
        if (amount <= 0) {
            return;
        }
        refundBaitItems(amount).forEach(s -> fishing.give(player, s));
    }

    List<ItemStack> refundBaitItems(int amount) {
        String id =
                api.content()
                        .snapshot()
                        .single(Balance.TYPE)
                        .string("fishing.trap.refund_bait_item")
                        .orElse("harbor:item/bait/earthworm");
        List<ItemStack> result = new ArrayList<>();
        try {
            api.content()
                    .snapshot()
                    .get(ItemDef.TYPE, ItemId.parse(id).id())
                    .ifPresent(
                            def -> {
                                int left = amount;
                                while (left > 0) {
                                    int n = Math.min(64, left);
                                    result.add(api.items().create(def, n));
                                    left -= n;
                                }
                            });
        } catch (IllegalArgumentException e) {
            log.warn("fishing.trap.refund_bait_item 형식이 틀렸습니다: {}", id);
        }
        return result;
    }

    /** Removal: refuse stale contents and commit the trap and all remaining bait together. */
    CompletableFuture<TrapAction> remove(Player player, TrapRow row, boolean menu) {
        if (!ready(player, row)) {
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.FAILED, row.id()));
        }
        if (!row.contents().isEmpty()) {
            api.messages().send(player, "fishing.trap.not_empty");
            return CompletableFuture.completedFuture(
                    TrapAction.of(TrapAction.Outcome.NOT_EMPTY, row.id()));
        }
        try {
            var mail = api.mail().orElseThrow();
            var items = boxItems(row);
            List<TrapPayout.Letter> letters = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                letters.add(
                        letter(mail, row.owner(), items.get(i), TrapPayout.boxRef(row.id(), i)));
            }
            return settle(
                    player,
                    row,
                    menu,
                    true,
                    mail,
                    api.database()
                            .async(
                                    c ->
                                            new Award(
                                                    TrapPayout.remove(c, row, letters)
                                                            ? letters
                                                            : List.of(),
                                                    List.of())));
        } catch (RuntimeException error) {
            log.warn("통발 회수 준비 실패 ({})", row.id(), error);
            return CompletableFuture.completedFuture(failed(player, row));
        }
    }

    List<ItemStack> boxItems(TrapRow row) {
        ItemDef trap =
                api.content()
                        .snapshot()
                        .get(ItemDef.TYPE, row.item().id())
                        .orElseThrow(() -> new IllegalStateException("Unknown trap " + row.item()));
        var result = new ArrayList<ItemStack>();
        result.add(api.items().create(trap, 1));
        var bait = refundBaitItems(row.bait());
        if (bait.stream().mapToInt(ItemStack::getAmount).sum() != row.bait()) {
            throw new IllegalStateException("Missing bait refund");
        }
        result.addAll(bait);
        return result;
    }
}
