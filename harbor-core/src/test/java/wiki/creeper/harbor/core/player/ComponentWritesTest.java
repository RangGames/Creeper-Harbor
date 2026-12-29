package wiki.creeper.harbor.core.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.PlayerComponent;

class ComponentWritesTest {
    private record Materials(int stones) implements PlayerComponent.InventoryBound {}

    private final Map<String, Object> saved = new HashMap<>();
    private final Map<String, SqlConsumer> pending = new HashMap<>();
    private final UUID id = UUID.randomUUID();
    private final SeasonId season = new SeasonId(1);
    private final String prefix = "player:" + id + ":";
    private final String bagKey = prefix + "c:inventory";
    private final PlayerComponent<String> inventory = component("inventory", "old");
    private final PlayerComponent<Materials> forge = component("fishing_forge", new Materials(12));
    private final PlayerComponent<Integer> other = component("progress", 0);
    private final Map<String, PlayerComponent<?>> components =
            Map.of(inventory.id(), inventory, forge.id(), forge, other.id(), other);
    private final PlayerState player =
            new PlayerState(
                    new PlayerRepository.Row(
                            id,
                            "player",
                            Instant.EPOCH,
                            0,
                            season,
                            null,
                            JobTier.FIRST,
                            1,
                            0,
                            0,
                            0,
                            0,
                            0),
                    Map.of("inventory", "old", "fishing_forge", new Materials(12), "progress", 0));
    private String broken = "";

    private <T> PlayerComponent<T> component(String name, T initial) {
        return new PlayerComponent<>(
                name,
                (c, uuid, cycle) -> initial,
                (c, uuid, cycle, value) -> {
                    assertEquals(id, uuid);
                    assertEquals(season, cycle);
                    if (name.equals(broken)) throw new SQLException("failed " + name);
                    saved.put(name, value);
                });
    }

    private void capture(boolean failed) {
        ComponentWrites.enqueue(pending::put, prefix, player, components, false, failed);
    }

    @Test
    void inventoryOnlyRecaptureKeepsTheMaterialsAndFreezesBothValues() throws SQLException {
        player.set(inventory, "rod +2");
        player.set(forge, new Materials(7));
        capture(false);
        player.set(inventory, "rod +2, new line");
        capture(false);
        assertEquals(Set.of(bagKey), pending.keySet());
        var write = assertInstanceOf(WriteBehindQueue.Durable.class, pending.get(bagKey));
        player.set(inventory, "rod +3");
        player.set(forge, new Materials(0));
        write.accept(null);
        assertEquals(
                Map.of("inventory", "rod +2, new line", "fishing_forge", new Materials(7)), saved);
    }

    @Test
    void failedInventoryCaptureDoesNotSplitTheNewMaterialCostFromTheTool() throws SQLException {
        player.set(inventory, "rod +1");
        capture(false);
        player.set(forge, new Materials(7));
        player.set(other, 3);
        capture(true);
        assertEquals(Set.of(bagKey, prefix + "c:progress"), pending.keySet());
        for (var entry : pending.values()) entry.accept(null);
        assertEquals(
                Map.of("inventory", "rod +1", "fishing_forge", new Materials(12), "progress", 3),
                saved);
        pending.clear();
        player.set(inventory, "rod +2");
        capture(false);
        pending.get(bagKey).accept(null);
        assertEquals("rod +2", saved.get("inventory"));
        assertEquals(new Materials(7), saved.get("fishing_forge"));
    }

    @Test
    void eitherSaverAbortsTheSameDurableWrite() {
        player.set(inventory, "rod +2");
        player.set(forge, new Materials(7));
        capture(false);
        assertTrue(pending.get(bagKey) instanceof WriteBehindQueue.Durable);
        for (String name : Set.of("inventory", "fishing_forge")) {
            broken = name;
            var error = assertThrows(SQLException.class, () -> pending.get(bagKey).accept(null));
            assertEquals("failed " + name, error.getMessage());
        }
    }
}
