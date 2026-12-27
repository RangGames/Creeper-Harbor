package wiki.creeper.harbor.core.api.mail;

import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.db.SqlFunction;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.core.api.ItemReceipt;

/** The session waits for the reward insert or the enqueue, never for a Bukkit receipt. */
final class RewardMail {
    private static final System.Logger LOG = System.getLogger("Harbor/Mail");
    private final WriteBehindQueue queue;
    private final Map<String, WriteBehindQueue.Durable> unsettled = new HashMap<>();
    private boolean stopping;

    RewardMail(WriteBehindQueue queue) {
        this.queue = queue;
    }

    void send(MailManager mail, UUID player, ItemStack item, String source, String refId) {
        int season = mail.api().infra().season().value();
        byte[] data = item.serializeAsBytes();
        var name = item.effectiveName();
        int count = item.getAmount();
        SqlFunction<Boolean> insert =
                c ->
                        MailRows.insert(
                                c, player, season, "item", data, 0, source, refId, false, null);
        var stored =
                submit(
                        player,
                        source,
                        refId,
                        () -> mail.api().database().async(insert),
                        c -> insert.apply(c));
        mail.api().players().holdSession(player, stored);
        var _ =
                stored.thenAccept(
                        added -> {
                            if (!added) return;
                            mail.notifyArrived(player);
                            mail.mainExecutor()
                                    .execute(
                                            () -> {
                                                var online = Bukkit.getPlayer(player);
                                                if (online != null)
                                                    ItemReceipt.show(
                                                            mail.api().messages(),
                                                            online,
                                                            "receipt.mail",
                                                            name,
                                                            count);
                                            });
                        });
    }

    synchronized CompletableFuture<Boolean> submit(
            UUID player,
            String source,
            String refId,
            Supplier<CompletableFuture<Boolean>> start,
            WriteBehindQueue.Durable retry) {
        String key = "player:" + player + ":mail:" + source + ":" + refId;
        if (stopping) {
            queue.enqueue(key, retry);
            return CompletableFuture.completedFuture(false);
        }
        if (unsettled.putIfAbsent(key, retry) != null) {
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> write;
        try {
            write = start.get();
        } catch (RuntimeException rejected) {
            write = CompletableFuture.failedFuture(rejected);
        }
        return write.handle(
                (inserted, error) -> {
                    synchronized (this) {
                        var outstanding = unsettled.remove(key);
                        if (outstanding == null) return false;
                        if (error == null) return Boolean.TRUE.equals(inserted);
                        queue.enqueue(key, outstanding);
                    }
                    LOG.log(Level.WARNING, "보상 우편 저장을 재시도합니다: " + key, error);
                    return false;
                });
    }

    // Shutdown does not wait for session holds. Queue every unresolved insert before flushing.
    // The unique recipient/source/reference key also covers a lost commit acknowledgement.
    synchronized void prepareShutdown() {
        stopping = true;
        unsettled.forEach(queue::enqueue);
        unsettled.clear();
    }
}
