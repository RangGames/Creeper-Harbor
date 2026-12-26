package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Location;
import org.bukkit.util.BlockVector;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;

class DungeonAccessTest {
    private static PlacedRoom room(int x, int width) {
        return new PlacedRoom(null, point(x, 40, -5), new BlockVector(width, 12, 11), List.of());
    }

    private static Location point(double x, double y, double z) {
        return new Location(null, x, y, z);
    }

    @Test
    void closedGateStopsMovementAndTeleportAtSameBlockBoundary() {
        var rooms = List.of(room(0, 20), room(20, 40), room(60, 30));
        assertTrue(DungeonAccess.reachable(rooms, 0, false, point(19.99, 42, 0)));
        assertFalse(DungeonAccess.reachable(rooms, 0, false, point(20, 42, 0)));
        assertTrue(DungeonAccess.reachable(rooms, 0, true, point(20, 42, 0)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(60, 42, 0)));
        assertTrue(DungeonAccess.reachable(rooms, 1, false, point(3, 42, 0)));
        assertFalse(DungeonAccess.reachable(rooms, 1, false, point(61, 42, 0)));
    }

    @Test
    void noCrossCellTravelOrEscapeThroughTheCeiling() {
        var rooms = List.of(room(0, 20));
        assertTrue(DungeonAccess.reachable(rooms, 0, true, point(0, 40, -5)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(3, 42, 512)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(3, 42, 6)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(3, 52, 0)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(3, 39.99, 0)));
        assertFalse(DungeonAccess.reachable(rooms, 0, true, point(20, 42, 0)));
    }

    @Test
    void noPartialLaunchOnRejectedMissingPendingOrFailedTeleports() {
        var ok = CompletableFuture.completedFuture(true);
        var rejected = CompletableFuture.completedFuture(false);
        var waiting = new CompletableFuture<Boolean>();
        var failed = CompletableFuture.<Boolean>failedFuture(new IllegalStateException());
        assertTrue(DungeonTransfers.allArrived(List.of(ok, ok), 2));
        assertFalse(DungeonTransfers.allArrived(List.of(ok), 2));
        assertFalse(DungeonTransfers.allArrived(List.of(ok, rejected), 2));
        assertFalse(DungeonTransfers.allArrived(List.of(ok, waiting), 2));
        assertFalse(DungeonTransfers.allArrived(List.of(ok, failed), 2));
        assertFalse(DungeonTransfers.allArrived(List.of(), 0));
    }
}
