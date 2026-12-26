package wiki.creeper.harbor.boss.instance;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotOffer;

/**
 * Main-thread gate between a confirmation and a proxy move. No other listener can acknowledge a
 * slot.
 */
final class RaidReceipts {
    private record Waiting(SlotOffer offer, CompletableFuture<Void> result) {}

    private final Map<String, Waiting> waiting = new HashMap<>();

    CompletableFuture<Void> expect(SlotOffer offer) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        if (waiting.putIfAbsent(offer.requestId(), new Waiting(offer, result)) != null)
            throw new IllegalStateException("Duplicate reservation");
        return result;
    }

    void accept(String sender, InstanceManager.SlotReady ready) {
        Waiting item = waiting.get(ready.requestId());
        if (item == null
                || !item.offer.server().equals(sender)
                || ready.slot() != item.offer.slot()) return;
        waiting.remove(ready.requestId());
        item.result.complete(null);
    }

    void reject(String id, Throwable error) {
        Waiting item = waiting.remove(id);
        if (item != null) item.result.completeExceptionally(error);
    }
}
