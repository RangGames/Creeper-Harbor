package wiki.creeper.harbor.core.player;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.BiConsumer;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.core.api.PlayerComponent;

/** Capture values on the main thread. Never read live player state in a queued write. */
final class ComponentWrites {
    private ComponentWrites() {}

    static void enqueue(
            BiConsumer<String, SqlConsumer> enqueue,
            String prefix,
            PlayerState state,
            Map<String, PlayerComponent<?>> components,
            boolean all,
            boolean inventoryFailed) {
        var dirty = state.drainDirtyComponents(all);
        boolean bag = dirty.contains("inventory");
        var together = new ArrayList<SqlConsumer>();
        for (var component : components.values()) {
            String id = component.id();
            Object value = state.component(id);
            if (value == null) continue;
            if (inventoryFailed
                    && (id.equals("inventory") || value instanceof PlayerComponent.InventoryBound))
                continue;
            // A later inventory-only save can coalesce with an unflushed upgrade.
            // Recapture even clean bound values, including on quit and server transfer.
            if (bag
                    && (id.equals("inventory")
                            || value instanceof PlayerComponent.InventoryBound)) {
                together.add(snapshot(state, component, value));
            } else if (dirty.contains(id)) {
                enqueue.accept(prefix + "c:" + id, snapshot(state, component, value));
            }
        }
        if (bag && !inventoryFailed) {
            WriteBehindQueue.Durable write =
                    connection -> {
                        for (var part : together) part.accept(connection);
                    };
            enqueue.accept(prefix + "c:inventory", write);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> SqlConsumer snapshot(
            PlayerState state, PlayerComponent<T> component, Object value) {
        var player = state.uuid();
        var season = state.season();
        return c -> component.saver().save(c, player, season, (T) value);
    }
}
