package wiki.creeper.harbor.core.api.mail;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.inventory.InventorySync;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Owns one pending delivery per session. A detached item is included in every inventory snapshot
 * until its receipt commits. Only then can a player use the live item. On disconnect the final
 * snapshot and the next login take over, never a second mail or a world drop.
 */
final class MailDeliveries {
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final Predicate<UUID> ready;

    // The DB worker checks that a delayed reservation did not outlive its session.
    private final Map<UUID, ItemClaim> reserving = new ConcurrentHashMap<>();
    private final Map<UUID, Pending> pending = new HashMap<>();

    private record Pending(
            Player player,
            ItemClaim claim,
            MailManager.Mail mail,
            ItemStack item,
            CompletableFuture<Boolean> result) {}

    MailDeliveries(HarborApi api, Tasks tasks, Logger log, Predicate<UUID> ready) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.ready = ready;
    }

    void start() {
        // The loader runs with the Redis session lock, before any join event or auto-claim.
        api.players()
                .register(
                        new PlayerComponent<>(
                                "mail_claims",
                                (c, owner, season) -> {
                                    try {
                                        return ItemClaim.recover(c, owner);
                                    } catch (java.sql.SQLException error) {
                                        // Core can start alone on an empty instance before Economy
                                        // creates mail.
                                        if (error.getErrorCode() == 1146
                                                || error.getErrorCode() == 1054) return 0;
                                        throw error;
                                    }
                                },
                                (c, owner, season, value) -> {}));
    }

    // CraftPlayer equality is by UUID. A quick reconnect has the same UUID but new storage.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameSession(Player left, @Nullable Player right) {
        return left == right;
    }

    static boolean current(Player player) {
        return player.isOnline() && sameSession(player, Bukkit.getPlayer(player.getUniqueId()));
    }

    void quit(Player player) {
        UUID owner = player.getUniqueId();
        reserving.remove(owner);
        Pending delivery = pending.get(owner);
        if (delivery != null && sameSession(delivery.player, player)) {
            // PlayerManager captures the final inventory at MONITOR. Keep the detached item
            // available through that callback, even if this listener runs first.
            var _ =
                    tasks.later(
                            1,
                            () -> {
                                if (pending.remove(owner, delivery))
                                    delivery.result.complete(false);
                            });
        }
    }

    InventorySync.@Nullable Attachment attachment(Player player) {
        Pending delivery = pending.get(player.getUniqueId());
        if (delivery == null || !sameSession(delivery.player, player)) return null;
        return new InventorySync.Attachment(delivery.item.clone(), delivery.claim::acknowledge);
    }

    private boolean active(Player player) {
        UUID owner = player.getUniqueId();
        return current(player)
                && !player.isDead()
                && api.players().get(owner).isPresent()
                && !api.players().frozen(owner)
                && ready.test(owner);
    }

    CompletableFuture<Boolean> claim(Player player, MailManager.Mail mail, ItemStack item) {
        UUID owner = player.getUniqueId();
        String encoded = mail.itemData();
        if (encoded == null || !active(player) || pending.containsKey(owner)) {
            return CompletableFuture.completedFuture(false);
        }
        byte[] expected = Base64.getDecoder().decode(encoded);
        ItemClaim claim = new ItemClaim(owner, mail.id());
        reserving.put(owner, claim);
        var reservation =
                api.database()
                        .async(
                                c -> {
                                    if (!claim.equals(reserving.get(owner))
                                            || !claim.reserve(c, expected)) return false;
                                    if (claim.equals(reserving.get(owner))) return true;
                                    claim.release(c);
                                    return false;
                                });
        api.players().holdSession(owner, reservation);
        return reservation
                .thenComposeAsync(
                        ok -> {
                            boolean current = reserving.remove(owner, claim);
                            if (!ok) return CompletableFuture.completedFuture(false);
                            if (!current || !active(player) || !InventorySync.fits(player, item)) {
                                return release(claim);
                            }
                            Pending delivery =
                                    new Pending(
                                            player, claim, mail, item, new CompletableFuture<>());
                            pending.put(owner, delivery);
                            save(delivery, 0);
                            return delivery.result;
                        },
                        tasks.main())
                .whenComplete((v, err) -> reserving.remove(owner, claim));
    }

    private CompletableFuture<Boolean> release(ItemClaim claim) {
        var work =
                api.database()
                        .async(
                                c -> {
                                    claim.release(c);
                                    return false;
                                });
        api.players().holdSession(claim.owner(), work);
        return work;
    }

    private void save(Pending delivery, int attempt) {
        UUID owner = delivery.claim.owner();
        if (!delivery.equals(pending.get(owner))) return;
        if (!active(delivery.player)) {
            // Death or a cancelled move may leave the same session active again.
            if (current(delivery.player)) {
                var _ = tasks.later(20, () -> save(delivery, attempt));
            }
            return;
        }
        var _ =
                api.players()
                        .saveNow(owner)
                        .thenCompose(v -> api.database().async(delivery.claim::acknowledged))
                        .whenCompleteAsync(
                                (confirmed, error) -> {
                                    if (error == null && Boolean.TRUE.equals(confirmed)) {
                                        // A successful quit snapshot also deserves a receipt in the
                                        // activity log.
                                        try {
                                            MailLog.claimed(owner, delivery.mail, delivery.item);
                                        } finally {
                                            apply(delivery);
                                        }
                                        return;
                                    }
                                    if (!delivery.equals(pending.get(owner))) return;
                                    // A failed flush may already be queued for retry. Keep the same
                                    // token across ambiguous commits and avoid flooding the log.
                                    if (attempt == 0 || attempt % 12 == 0) {
                                        log.warn(
                                                "우편 인벤토리 저장을 다시 시도합니다: {} {}",
                                                owner,
                                                delivery.claim.id(),
                                                error);
                                    }
                                    var _ =
                                            tasks.later(
                                                    Math.min(100L, 20L * (attempt + 1)),
                                                    () -> save(delivery, attempt + 1));
                                    if (attempt == 0 && current(delivery.player)) {
                                        api.messages().send(delivery.player, "economy.mail.saving");
                                    }
                                },
                                tasks.main());
    }

    private void apply(Pending delivery) {
        UUID owner = delivery.claim.owner();
        if (!delivery.equals(pending.get(owner))) return;
        if (!active(delivery.player)) {
            if (current(delivery.player)) {
                var _ = tasks.later(10, () -> apply(delivery));
            }
            return;
        }
        int given = InventorySync.applyDelivery(delivery.player, delivery.item);
        pending.remove(owner, delivery);
        try {
            if (given != 0) {
                ItemReceipt.show(
                        api.messages(),
                        delivery.player,
                        "receipt.inventory",
                        delivery.item.effectiveName(),
                        given);
            }
            if (given < delivery.item.getAmount()) {
                api.messages().send(delivery.player, "economy.mail.pending_space");
            }
        } finally {
            delivery.result.complete(true);
        }
    }
}
