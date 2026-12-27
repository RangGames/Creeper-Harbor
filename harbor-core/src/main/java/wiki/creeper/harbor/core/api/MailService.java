package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;

/**
 * Mailbox (docs 20 0.2, 7.4). Core registers the service on every gameplay backend. Fishing
 * (automatic trap collection), Quest (reward returns) and Collection (failed donation returns)
 * depend only on Core, so no circular dependency with Economy arises. If there is no implementation
 * (if {@link HarborApi#mail()} is empty), the caller defers. Safe to call from any thread; results
 * complete after the DB commit.
 */
public interface MailService {

    CompletableFuture<Void> sendItem(
            UUID player, ItemStack item, String source, @Nullable String refId);

    /**
     * A direct reward that must survive a transfer. Main thread. Every stack in a payout has its
     * own stable reference. Display a receipt only for a newly committed reward.
     */
    void sendReward(UUID player, ItemStack item, String source, String refId);

    /** Gold mail: granted to the ledger as MAIL_GOLD when claimed. */
    CompletableFuture<Void> sendGold(UUID player, long gold, String source, @Nullable String refId);

    /** Number of unclaimed mails. */
    CompletableFuture<Integer> unclaimed(UUID player);

    /**
     * Inserts item mail inside the caller's transaction (proposed). Committed together with other
     * DB changes (row deletion, etc.) so that a server crash in between can't lose the item or
     * deliver it twice. Does nothing if the same (recipient, source, refId) already exists. Items
     * are serialized at call time (call on the main thread). After committing, call {@link
     * #notifyArrived}.
     */
    SqlConsumer sendItemInTx(UUID player, ItemStack item, String source, String refId);

    /**
     * Attempts to claim one committed item mail for the current session. Called on the main thread.
     * Chain the returned future before starting another claim. On false or failure, notify the
     * recipient and leave recovery to the mailbox. Never issue another copy.
     */
    default CompletableFuture<Boolean> autoClaimItem(Player player, String source, String refId) {
        return CompletableFuture.completedFuture(false);
    }

    /**
     * Notifies the recipient that mail has arrived (including on other servers). Call after
     * committing {@link #sendItemInTx}.
     */
    void notifyArrived(UUID player);
}
