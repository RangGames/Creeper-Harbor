package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.mail.TradeGuard;

/**
 * Pay for an in-place change without taking custody of the tool. A persisted intent and the old
 * item precede the debit. The new item and removal of the intent share one inventory snapshot. A
 * surviving intent therefore means the change was never persisted and any debit is refundable.
 */
public final class EquipmentPayments implements Listener {
    public enum Status {
        OK,
        NO_GOLD,
        BUSY,
        CHANGED,
        REFUNDED,
        FAILED,
        PENDING
    }

    private static final NamespacedKey INTENT = new NamespacedKey("harbor", "equipment_payment");
    private static final Pattern FORMAT =
            Pattern.compile("(repair|rodench):([1-9][0-9]{0,9}):[a-f0-9]{32}");
    private final HarborApi api;
    private final TradeGuard guard;
    private final Predicate<UUID> synced;
    private final Executor main;
    private final Logger log;

    public EquipmentPayments(
            HarborApi api, TradeGuard guard, Predicate<UUID> synced, Executor main, Logger log) {
        this.api = api;
        this.guard = guard;
        this.synced = synced;
        this.main = main;
        this.log = log;
    }

    static String reference(LedgerReason reason, int season, UUID nonce) {
        String prefix =
                switch (reason) {
                    case REPAIR -> "repair";
                    case ROD_ENCHANT -> "rodench";
                    default -> throw new IllegalArgumentException("Unsupported equipment payment");
                };
        return prefix + ":" + season + ":" + nonce.toString().replace("-", "");
    }

    public boolean available(Player p) {
        var id = p.getUniqueId();
        if (!p.isOnline()
                || p.isDead()
                || !synced.test(id)
                || api.players().frozen(id)
                || DockBag.active(p)
                || guard.busy(id)) return false;
        if (!p.getPersistentDataContainer().has(INTENT)) return true;
        // A login may have overlapped another trade, or the ledger may have been unavailable.
        recover(p);
        return false;
    }

    private record Order(
            Player player,
            HarborPlayer hp,
            LedgerReason reason,
            String ref,
            long cost,
            BooleanSupplier valid,
            Runnable apply) {}

    private boolean current(Player p, HarborPlayer hp) {
        return p.isOnline()
                && hp.equals(api.players().get(hp.uuid()).orElse(null))
                && synced.test(hp.uuid())
                && !api.players().frozen(hp.uuid());
    }

    private static boolean matches(Player p, int slot, ItemStack expected) {
        var inv = p.getInventory();
        return !p.isDead()
                && !DockBag.active(p)
                && inv.getHeldItemSlot() == slot
                && expected.getAmount() == 1
                && !ItemProtection.locked(expected)
                && expected.equals(inv.getItemInMainHand());
    }

    /** Main thread. Both stacks must be detached copies. Recheck the quote after async work. */
    public CompletableFuture<Status> change(
            Player p,
            int slot,
            ItemStack expected,
            ItemStack replacement,
            long cost,
            LedgerReason reason,
            BooleanSupplier valid) {
        if (!available(p)) return result(Status.BUSY);
        if (cost < 0
                || replacement.getAmount() != 1
                || replacement.getType() != expected.getType()
                || !matches(p, slot, expected)
                || !valid.getAsBoolean()) return result(Status.CHANGED);
        var hp = api.players().get(p);
        UUID id = hp.uuid();
        String ref = reference(reason, hp.season().value(), UUID.randomUUID());
        var ticket = guard.begin(id);
        if (ticket.isEmpty()) return result(Status.BUSY);
        var before = expected.clone();
        var after = replacement.clone();
        BooleanSupplier same =
                () ->
                        current(p, hp)
                                && matches(p, slot, before)
                                && ref.equals(
                                        p.getPersistentDataContainer()
                                                .get(INTENT, PersistentDataType.STRING))
                                && valid.getAsBoolean();
        CompletableFuture<Status> work;
        try {
            if (cost == 0) {
                p.getInventory().setItem(slot, after);
                work = save(id, Status.OK);
            } else {
                var order =
                        new Order(
                                p,
                                hp,
                                reason,
                                ref,
                                cost,
                                same,
                                () -> p.getInventory().setItem(slot, after));
                work = checkpoint(order);
            }
        } catch (RuntimeException error) {
            work = CompletableFuture.failedFuture(error);
        }
        return track(hp, ticket.get(), work);
    }

    private CompletableFuture<Status> checkpoint(Order order) {
        var p = order.player();
        var hp = order.hp();
        String ref = order.ref();
        p.getPersistentDataContainer().set(INTENT, PersistentDataType.STRING, ref);
        return api.players()
                .saveNow(hp.uuid())
                .handleAsync(
                        (ignored, error) -> {
                            if (error == null) return true;
                            // No debit was attempted. Allow a retry as soon as storage recovers.
                            log.error("결제 전 장비를 저장하지 못했습니다. {}", hp.uuid(), error);
                            removeIntent(p, hp, ref);
                            return false;
                        },
                        main)
                .thenCompose(
                        saved -> {
                            if (!saved) return result(Status.FAILED);
                            if (!order.valid().getAsBoolean())
                                return clear(p, hp, ref, Status.CHANGED);
                            return debit(order);
                        });
    }

    private CompletableFuture<Status> debit(Order order) {
        var p = order.player();
        var hp = order.hp();
        String ref = order.ref();
        return api.currency()
                .take(hp.uuid(), Currency.GOLD, order.cost(), order.reason(), ref)
                .thenComposeAsync(
                        paid -> {
                            if (paid instanceof Result.Err<Long, LedgerError>(LedgerError error)) {
                                if (error == LedgerError.INSUFFICIENT_FUNDS)
                                    return clear(p, hp, ref, Status.NO_GOLD);
                                return resolve(p, hp, order.reason(), ref);
                            }
                            if (!order.valid().getAsBoolean())
                                return refund(p, hp, order.reason(), ref, order.cost());
                            order.apply().run();
                            return clear(p, hp, ref, Status.OK);
                        },
                        main);
    }

    private CompletableFuture<Status> track(
            HarborPlayer hp, TradeGuard.Ticket ticket, CompletableFuture<Status> work) {
        var completion =
                ticket.track(
                        work.exceptionallyAsync(
                                error -> {
                                    log.error("장비 결제 상태를 다음 접속에서 다시 확인합니다. {}", hp.uuid(), error);
                                    return Status.PENDING;
                                },
                                main));
        api.players().holdSession(hp.uuid(), completion);
        return completion;
    }

    private static CompletableFuture<Status> result(Status status) {
        return CompletableFuture.completedFuture(status);
    }

    private CompletableFuture<Status> save(UUID id, Status status) {
        return api.players().saveNow(id).thenApplyAsync(ignored -> status, main);
    }

    private boolean removeIntent(Player p, HarborPlayer hp, String ref) {
        if (!current(p, hp)
                || !ref.equals(
                        p.getPersistentDataContainer().get(INTENT, PersistentDataType.STRING)))
            return false;
        p.getPersistentDataContainer().remove(INTENT);
        return true;
    }

    private CompletableFuture<Status> clear(Player p, HarborPlayer hp, String ref, Status status) {
        return removeIntent(p, hp, ref) ? save(hp.uuid(), status) : result(status);
    }

    private CompletableFuture<Status> refund(
            Player p, HarborPlayer hp, LedgerReason reason, String ref, long debit) {
        return api.currency()
                .give(hp.uuid(), Currency.GOLD, debit, reason, ref + ":refund")
                .thenComposeAsync(
                        r -> {
                            if (r instanceof Result.Err<Long, LedgerError>(LedgerError error)
                                    && error != LedgerError.DUPLICATE)
                                return result(Status.PENDING);
                            return clear(p, hp, ref, Status.REFUNDED);
                        },
                        main);
    }

    // Never trust an amount supplied by item data or by an inventory restore.
    private CompletableFuture<Status> resolve(
            Player p, HarborPlayer hp, LedgerReason reason, String ref) {
        UUID id = hp.uuid();
        return api.database()
                .async(
                        c -> {
                            try (var st =
                                    c.prepareStatement(
                                            "SELECT delta FROM ledger WHERE uuid=? AND currency='GOLD' AND reason=? AND ref_id=? AND delta<0")) {
                                st.setString(1, id.toString());
                                st.setString(2, reason.name());
                                st.setString(3, ref);
                                try (var rs = st.executeQuery()) {
                                    return rs.next() ? -rs.getLong(1) : 0L;
                                }
                            }
                        })
                .thenComposeAsync(
                        debit ->
                                debit > 0
                                        ? refund(p, hp, reason, ref, debit)
                                        : clear(p, hp, ref, Status.FAILED),
                        main);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void join(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    private void recover(Player p) {
        UUID id = p.getUniqueId();
        if (!synced.test(id) || guard.busy(id) || api.players().frozen(id)) return;
        var data = p.getPersistentDataContainer();
        if (!data.has(INTENT)) return;
        String ref =
                data.has(INTENT, PersistentDataType.STRING)
                        ? data.getOrDefault(INTENT, PersistentDataType.STRING, "")
                        : "";
        var hp = api.players().get(p);
        var match = FORMAT.matcher(ref);
        if (!match.matches() || !match.group(2).equals(Integer.toString(hp.season().value()))) {
            log.warn("현재 시즌의 장비 결제가 아닌 기록을 제거합니다. {}", id);
            p.getPersistentDataContainer().remove(INTENT);
            api.players().saveSoon(id);
            return;
        }
        var ticket = guard.begin(id);
        if (ticket.isEmpty()) return;
        var reason =
                match.group(1).equals("repair") ? LedgerReason.REPAIR : LedgerReason.ROD_ENCHANT;
        var _ =
                track(hp, ticket.get(), resolve(p, hp, reason, ref))
                        .thenAcceptAsync(
                                status -> {
                                    if (!current(p, hp)) return;
                                    if (status == Status.REFUNDED)
                                        api.messages().send(p, "equipment.refunded");
                                    if (status == Status.PENDING)
                                        api.messages().send(p, "equipment.pending");
                                },
                                main);
    }
}
