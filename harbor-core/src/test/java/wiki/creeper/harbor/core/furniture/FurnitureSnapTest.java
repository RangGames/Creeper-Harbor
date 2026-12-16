package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class FurnitureSnapTest {

    @Test
    void shelvesFaceOutFromTheClickedWall() {
        assertEquals(0f, FurnitureManager.wallYaw(BlockFace.SOUTH, 42f));
        assertEquals(90f, FurnitureManager.wallYaw(BlockFace.WEST, 42f));
        assertEquals(180f, FurnitureManager.wallYaw(BlockFace.NORTH, 42f));
        assertEquals(270f, FurnitureManager.wallYaw(BlockFace.EAST, 42f));
        assertEquals(42f, FurnitureManager.wallYaw(BlockFace.UP, 42f));
    }

    @Test
    void bedsCoverThreeRowsAtFloorHeightInEveryDirection() {
        for (int yaw : new int[] {0, 90, 180, 270}) {
            int dx = (int) Math.round(Math.cos(Math.toRadians(yaw)));
            int dz = (int) Math.round(Math.sin(Math.toRadians(yaw)));
            for (int span : new int[] {1, 2}) {
                Location center = new Location(null, -4.5, 70, 2.5, yaw, 0);
                if (span == 2) center.add(dx * 0.49, 0, dz * 0.49);
                var cells = BedLayout.positions(center, span, false);
                assertEquals(3 * span, cells.size());
                assertEquals(span, BedLayout.positions(center, span, true).size());
                for (int i = 0; i < cells.size(); i++) {
                    Location cell = cells.get(i);
                    assertEquals(70, cell.getBlockY());
                    assertEquals(-5 + dx * (i / 3) - dz * (i % 3 - 1), cell.getBlockX());
                    assertEquals(2 + dz * (i / 3) + dx * (i % 3 - 1), cell.getBlockZ());
                }
            }
        }
    }

    @Test
    void snapsToRotationSteps() {
        assertEquals(0f, FurnitureManager.snap(10f, 4));
        assertEquals(90f, FurnitureManager.snap(80f, 4));
        assertEquals(270f, FurnitureManager.snap(-95f, 4));
        assertEquals(45f, FurnitureManager.snap(40f, 8));
        assertEquals(0f, FurnitureManager.snap(359f, 8));
        assertEquals(22.5f, FurnitureManager.snap(20f, 16));
    }
}
