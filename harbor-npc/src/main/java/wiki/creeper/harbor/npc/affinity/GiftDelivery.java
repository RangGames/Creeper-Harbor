package wiki.creeper.harbor.npc.affinity;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.item.FishLedger;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.entity.NpcManager;

/** One confirmation, one slot and at most one outstanding unique gift per player. */
final class GiftDelivery implements HandoffBlocker {
    private final HarborApi api;
    private final Tasks tasks;
    private final NpcManager npcs;
    private final DialogService dialogs;
    private final AffinityManager affinity;
    private final Logger log;
    private final Map<UUID, CompletableFuture<Void>> pending = new HashMap<>();

    GiftDelivery(
            HarborApi api,
            Tasks tasks,
            NpcManager npcs,
            DialogService dialogs,
            AffinityManager affinity,
            Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.npcs = npcs;
        this.dialogs = dialogs;
        this.affinity = affinity;
        this.log = log;
    }

    @Override
    public Verdict check(Player player, String destination) {
        var work = pending.get(player.getUniqueId());
        return work == null ? ALLOW : new Delay(work);
    }

    boolean busy(Player player) {
        return pending.containsKey(player.getUniqueId());
    }

    private record Offer(NpcDef npc, int slot, ItemStack shown, HarborItem item, LocalDate day) {
        @Nullable UUID uid() {
            return item instanceof HarborItem.Fish fish ? fish.uid() : null;
        }
    }

    void confirm(Player player, NpcDef npc, int slot, ItemStack shown, HarborItem item) {
        var offer = new Offer(npc, slot, shown, item, api.time().gameDay());
        player.closeInventory();
        if (busy(player) || !ready(player, offer)) return;
        var msg = api.messages();
        var name = Placeholder.component("item", shown.effectiveName());
        boolean dislike =
                affinity.knownReaction(player, npc, item).orElse(null) == GiftReaction.DISLIKE;
        // Unknown tastes use exactly the same prompt, order and colours.
        List<Component> pages = new java.util.ArrayList<>();
        if (offer.uid() != null) pages.add(msg.get("resident.gift.unique", name));
        pages.add(msg.get(dislike ? "resident.gift.disliked" : "resident.gift.confirm", name));
        dialogs.present(
                player,
                npc.id(),
                new Speech(
                        null,
                        null,
                        pages,
                        List.of(
                                SpeechChoice.of(msg.get("resident.gift.repick")),
                                SpeechChoice.of(msg.get("npc.gift.confirm_yes")))),
                choice -> {
                    if (choice == 0 && ready(player, offer)) affinity.openGift(player, npc.id());
                    if (choice == 1) give(player, offer);
                });
    }

    /**
     * Re-check the actual item, date, daily quota and proximity after every asynchronous boundary.
     */
    private boolean ready(Player player, Offer offer) {
        if (!player.isOnline()
                || player.isDead()
                || api.players().frozen(player.getUniqueId())
                || npcs.busyReason(player).isPresent()) return false;
        var npc = offer.npc();
        if (!npcs.isNear(player, npc.id(), affinity.balance().optionDistance())) {
            api.messages().send(player, "npc.dialog.too_far");
            return false;
        }
        var held = player.getInventory().getItem(offer.slot());
        if (!offer.day().equals(api.time().gameDay())
                || !npc.equals(npcs.def(npc.id()).orElse(null))
                || held == null
                || held.isEmpty()
                || !held.isSimilar(offer.shown())
                || (offer.uid() != null && held.getAmount() != 1)
                || affinity.giftItem(npc, held).filter(offer.item()::equals).isEmpty()) {
            api.messages().send(player, "npc.gift.changed");
            return false;
        }
        if (!GiftPolicy.spare(held.getAmount(), reserved(player).getOrDefault(offer.slot(), 0))) {
            api.messages().send(player, "resident.gift.reserved");
            return false;
        }
        if (affinity.giftsLeft(player, npc, offer.day()) <= 0) {
            api.messages().send(player, "npc.gift.already");
            return false;
        }
        return true;
    }

    Map<Integer, Integer> reserved(Player player) {
        return api.service(wiki.creeper.harbor.core.api.DeliveryReserve.class)
                .map(r -> r.required(player, player.getInventory().getStorageContents()))
                .orElse(Map.of());
    }

    private void give(Player player, Offer offer) {
        if (busy(player) || !ready(player, offer)) return;
        UUID uid = offer.uid();
        if (uid == null) {
            consume(player, offer);
            return;
        }
        // Leave the fish in place until the ledger accepts it. Release our own reservation
        // if the player leaves or changes the slot while the database is working.
        UUID owner = player.getUniqueId();
        CompletableFuture<Void> work =
                api.database()
                        .async(
                                c ->
                                        FishLedger.transition(
                                                c,
                                                uid,
                                                FishLedger.State.ACTIVE,
                                                FishLedger.State.GIFTED))
                        .thenComposeAsync(
                                ok -> {
                                    if (!Boolean.TRUE.equals(ok)) {
                                        if (player.isOnline())
                                            api.messages().send(player, "npc.gift.invalid");
                                        return CompletableFuture.<Void>completedFuture(null);
                                    }
                                    if (!ready(player, offer)) {
                                        return api.database()
                                                .asyncVoid(
                                                        c -> {
                                                            if (!FishLedger.transition(
                                                                    c,
                                                                    uid,
                                                                    FishLedger.State.GIFTED,
                                                                    FishLedger.State.ACTIVE)) {
                                                                log.error(
                                                                        "Could not release pending NPC gift {}",
                                                                        uid);
                                                            }
                                                        });
                                    }
                                    consume(player, offer);
                                    return CompletableFuture.<Void>completedFuture(null);
                                },
                                tasks.main());
        pending.put(owner, work);
        api.players().holdSession(owner, work);
        var _ =
                work.whenCompleteAsync(
                        (ignored, error) -> {
                            pending.remove(owner, work);
                            if (error != null) {
                                log.error("Could not complete NPC gift {}", uid, error);
                                if (player.isOnline())
                                    api.messages().send(player, "resident.gift.failed");
                            }
                        },
                        tasks.main());
    }

    private void consume(Player player, Offer offer) {
        ItemStack held =
                java.util.Objects.requireNonNull(player.getInventory().getItem(offer.slot()));
        int left = held.getAmount() - 1;
        player.getInventory().setItem(offer.slot(), left == 0 ? null : held.asQuantity(left));
        affinity.reward(player, offer.npc(), offer.item(), offer.day());
        api.players().saveSoon(player.getUniqueId());
    }
}
