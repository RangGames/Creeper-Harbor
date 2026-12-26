package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.boss.content.BossBalance;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.fishing.api.CatchOptions;

/**
 * Delivery of pending boss rewards (docs 20 10.4 steps 4-5): puts pending rows into the inventory,
 * marks them in PDC harbor:boss_delivered, saves, then closes the rows. Main thread only.
 */
final class RewardDelivery {

    private final EncounterManager mgr;
    private final HarborApi api;

    RewardDelivery(EncounterManager mgr) {
        this.mgr = mgr;
        this.api = mgr.api();
    }

    /**
     * Delivers unclaimed rewards (steps 4-5). IDs already in the PDC only close their row. If the
     * inventory is short on space, the rest stays to be claimed again with /boss claim.
     *
     * @param notifyEmpty whether to notify even when there is nothing to receive (/boss claim)
     */
    void deliverPending(Player player, boolean notifyEmpty) {
        UUID uuid = player.getUniqueId();
        var _ =
                api.database()
                        .async(c -> BossRepository.undelivered(c, uuid))
                        .thenAcceptAsync(
                                list -> deliver(player, list, notifyEmpty), mgr.tasks().main())
                        .exceptionally(
                                err -> {
                                    mgr.log()
                                            .warn(
                                                    "미지급 보상 조회 실패 {}: {}",
                                                    uuid,
                                                    String.valueOf(err.getMessage()));
                                    return null;
                                });
    }

    CompletableFuture<List<PendingReward>> pending(UUID player) {
        CompletableFuture<List<PendingReward>> out = new CompletableFuture<>();
        var _ =
                api.database()
                        .async(c -> BossRepository.undelivered(c, player))
                        .whenCompleteAsync(
                                (list, err) -> {
                                    if (err != null) {
                                        out.completeExceptionally(err);
                                    } else {
                                        out.complete(list);
                                    }
                                },
                                mgr.tasks().main());
        return out;
    }

    // saveNow is a no-op once the transfer snapshot has been taken. Leave those rows open.
    @SuppressWarnings(
            "ReferenceEquality") // An old Player instance can equal a new session by UUID.
    private boolean writable(Player player) {
        UUID id = player.getUniqueId();
        return player.isOnline()
                && Bukkit.getPlayer(id) == player
                && api.players().get(id).isPresent()
                && !api.players().frozen(id);
    }

    private void deliver(Player player, List<PendingReward> list, boolean notifyEmpty) {
        if (!writable(player)) return;
        if (list.isEmpty()) {
            if (notifyEmpty) api.messages().send(player, "boss.reward.nothing");
            return;
        }
        RewardBatch batch =
                RewardBatch.claim(list, BossItems.delivered(player), r -> grant(player, r));
        if (batch.full()) api.messages().send(player, "boss.reward.inventory_full");
        if (batch.unavailable() && notifyEmpty) {
            api.messages().send(player, "boss.reward.unavailable");
        }
        if (batch.close().isEmpty() || !writable(player)) return;

        UUID uuid = player.getUniqueId();
        var saved =
                batch.afterSave(
                        api.players().saveNow(uuid),
                        ids -> api.database().asyncVoid(c -> BossRepository.markDelivered(c, ids)));
        api.players().holdSession(uuid, saved);
        var _ =
                saved.exceptionally(
                        e -> {
                            mgr.log().warn("보스 보상 지급 기록 실패 {}: {}", uuid, e.getMessage());
                            return null;
                        });
    }

    /** Validate the entire row and reserve enough room before firing any catch events. */
    private RewardBatch.Result grant(Player player, PendingReward row) {
        if (!writable(player) || !row.player().equals(player.getUniqueId())) {
            return RewardBatch.Result.UNAVAILABLE;
        }
        var inventory = player.getInventory();
        List<ItemStack> stacks = new ArrayList<>();
        List<FishDef> fish = new ArrayList<>();
        long slots = 0;
        try {
            for (PendingReward.Entry entry : row.entries()) {
                if (entry.count() < 1 || entry.id() == null) {
                    throw new IllegalArgumentException("Invalid reward entry " + entry);
                }
                if ("fish".equals(entry.type())) {
                    if (entry.count() != 1)
                        throw new IllegalArgumentException("Invalid fish count");
                    FishId id = FishId.parse(entry.id());
                    FishDef def =
                            api.content()
                                    .snapshot()
                                    .get(FishDef.TYPE, id.id())
                                    .orElseThrow(() -> new IllegalArgumentException(entry.id()));
                    fish.add(def);
                    if (!def.releaseOnly()) slots++;
                } else if ("item".equals(entry.type())) {
                    ItemStack stack =
                            mgr.items()
                                    .create(ItemId.parse(entry.id()), entry.count())
                                    .orElseThrow(() -> new IllegalArgumentException(entry.id()));
                    String uid = entry.uid();
                    if (uid != null) {
                        stack.editPersistentDataContainer(
                                pdc ->
                                        pdc.set(
                                                BossItems.BOSS_UID,
                                                org.bukkit.persistence.PersistentDataType.STRING,
                                                uid));
                    }
                    int max = Math.min(inventory.getMaxStackSize(), stack.getMaxStackSize());
                    slots += Math.ceilDiv(entry.count(), max);
                    stacks.add(stack);
                } else {
                    throw new IllegalArgumentException("Unknown reward type " + entry.type());
                }
            }
            long empty =
                    Arrays.stream(inventory.getStorageContents())
                            .filter(s -> s == null || s.isEmpty())
                            .count();
            if (slots > empty) return RewardBatch.Result.FULL;

            BossBalance bb = mgr.balance();
            for (FishDef def : fish) {
                var result =
                        mgr.fishing()
                                .createCatch(
                                        player,
                                        def.id(),
                                        new CatchOptions(
                                                bb.captureQualityStars(), bb.captureLuck(), true))
                                .orElseThrow(
                                        () -> new IllegalArgumentException(def.id().toString()));
                ItemStack stack = result.stack();
                if (stack != null) stacks.add(stack);
                else if (!def.releaseOnly())
                    throw new IllegalArgumentException(def.id().toString());
            }
        } catch (IllegalArgumentException e) {
            mgr.log().warn("보상 지급 보류 {}: {}", row.id(), e.getMessage());
            return RewardBatch.Result.UNAVAILABLE;
        }
        if (!writable(player)) return RewardBatch.Result.UNAVAILABLE;

        // Bukkit can mutate both the input stack and the live inventory while inserting.
        ItemStack[] before = inventory.getStorageContents();
        for (int i = 0; i < before.length; i++) {
            if (before[i] != null) before[i] = before[i].clone();
        }
        try {
            for (ItemStack stack : stacks) {
                if (!inventory.addItem(stack.clone()).isEmpty()) {
                    inventory.setStorageContents(before);
                    return RewardBatch.Result.FULL;
                }
            }
            BossItems.markDelivered(player, List.of(row.id().toString()));
        } catch (RuntimeException error) {
            inventory.setStorageContents(before);
            throw error;
        }
        for (ItemStack stack : stacks) {
            ItemReceipt.show(
                    api.messages(),
                    player,
                    "receipt.inventory",
                    stack.effectiveName(),
                    stack.getAmount());
        }
        return RewardBatch.Result.GRANTED;
    }
}
