package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    void snapsToRotationSteps() {
        assertEquals(0f, FurnitureManager.snap(10f, 4));
        assertEquals(90f, FurnitureManager.snap(80f, 4));
        assertEquals(270f, FurnitureManager.snap(-95f, 4));
        assertEquals(45f, FurnitureManager.snap(40f, 8));
        assertEquals(0f, FurnitureManager.snap(359f, 8));
        assertEquals(22.5f, FurnitureManager.snap(20f, 16));
    }
}
