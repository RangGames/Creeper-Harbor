package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.ItemReceipt;

/**
 * Direct arrival kits and items returned from a failed delivery. Main thread only. Quest reward
 * overflow uses the completion transaction in RewardItems.
 */
final class ItemDelivery {

    private final QuestEngine engine;

    ItemDelivery(QuestEngine engine) {
        this.engine = engine;
    }

    /** Direct starter tool on first arrival. */
    void deliverItem(Player player, ItemStack stack, String ref) {
        if (engine.api.players().frozen(player.getUniqueId())) {
            // the server-move snapshot has already been taken, so items put in the inventory would
            // not be saved
            sendMail(player.getUniqueId(), stack, ref, null);
            return;
        }
        Map<Integer, ItemStack> left = ItemReceipt.insert(engine.api.messages(), player, stack);
        if (left.isEmpty()) {
            return;
        }
        for (ItemStack rest : left.values()) {
            sendMail(player.getUniqueId(), rest, ref, player.getLocation());
        }
    }

    void sendMail(UUID uuid, ItemStack stack, String ref, @Nullable Location fallback) {
        Optional<wiki.creeper.harbor.core.api.MailService> mail = engine.api.mail();
        if (mail.isPresent()) {
            var name = stack.effectiveName();
            int count = stack.getAmount();
            var _ =
                    mail.get()
                            .sendItem(uuid, stack, "quest", ref)
                            .thenRunAsync(
                                    () -> {
                                        Player recipient = Bukkit.getPlayer(uuid);
                                        if (recipient != null)
                                            ItemReceipt.show(
                                                    engine.api.messages(),
                                                    recipient,
                                                    "receipt.mail",
                                                    name,
                                                    count);
                                    },
                                    engine.mainExecutor());
            return;
        }
        if (fallback != null && fallback.getWorld() != null) {
            fallback.getWorld().dropItemNaturally(fallback, stack);
            Player recipient = Bukkit.getPlayer(uuid);
            if (recipient != null)
                ItemReceipt.show(
                        engine.api.messages(),
                        recipient,
                        "receipt.ground",
                        stack.effectiveName(),
                        stack.getAmount());
        } else {
            engine.log.error("우편함이 없어 퀘스트 아이템을 줄 수 없습니다 (관리자 복구 필요): {} {}", uuid, stack);
        }
    }

    /**
     * Return every removed stack. A later failed report is a separate refund, even for the same
     * quest.
     */
    CompletableFuture<Void> giveBack(UUID uuid, List<ItemStack> removed) {
        Player player = Bukkit.getPlayer(uuid);
        List<ItemStack> post = new ArrayList<>();
        if (player != null && player.isOnline() && !engine.api.players().frozen(uuid)) {
            for (var stack : removed) post.addAll(player.getInventory().addItem(stack).values());
            if (!removed.isEmpty()) engine.api.players().saveSoon(uuid);
        } else post.addAll(removed);
        if (post.isEmpty()) return CompletableFuture.completedFuture(null);

        var mail = engine.api.mail().orElseThrow();
        String refund = "return:" + UUID.randomUUID();
        var letters = new ArrayList<SqlConsumer>();
        for (var item : post) {
            letters.add(mail.sendItemInTx(uuid, item, "quest", refund + ":" + letters.size()));
        }
        SqlConsumer batch =
                c -> {
                    for (var letter : letters) letter.accept(c);
                };
        return engine.api
                .database()
                .asyncVoid(batch)
                .whenComplete(
                        (v, error) -> {
                            if (error == null) {
                                mail.notifyArrived(uuid);
                            } else {
                                // Retry the same keys, including on quit, if the database
                                // temporarily went away.
                                engine.api
                                        .writeBehind()
                                        .enqueue("player:" + uuid + ":quest:" + refund, batch);
                                engine.log.warn("납품 반환 우편 저장 재시도: {} {}", uuid, refund, error);
                            }
                        });
    }
}
