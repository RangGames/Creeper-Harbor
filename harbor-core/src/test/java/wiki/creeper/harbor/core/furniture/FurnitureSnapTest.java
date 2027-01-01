package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.furniture.FurnitureManager.BlockUse;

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
    void shelvesCanFaceBothAdjacentDiagonalsButNotIntoTheWall() {
        for (var face : List.of(BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST)) {
            float normal = FurniturePlacement.wallYaw(face, 0);
            for (int sign : new int[] {-1, 1}) {
                assertEquals(
                        (normal + sign * 45 + 360) % 360,
                        FurniturePlacement.shelfYaw(face, normal + sign * 43, 8));
                assertEquals(normal, FurniturePlacement.shelfYaw(face, normal + sign * 82, 8));
                assertEquals(normal, FurniturePlacement.shelfYaw(face, normal + sign * 15, 8));
            }
        }
        assertEquals(315, FurniturePlacement.shelfYaw(BlockFace.UP, -50, 8));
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
    void signsAlignExactlyWithoutChangingSolidFurniture() {
        for (int yaw : new int[] {0, 90, 180, 270}) {
            Location base = new Location(null, -57.5, 111, 11.5, yaw, 0);
            Location center = FurnitureManager.spanCenter(base, 0.5, false);
            assertEquals(yaw == 0 ? -57.0 : yaw == 180 ? -58.0 : -57.5, center.getX());
            assertEquals(yaw == 90 ? 12.0 : yaw == 270 ? 11.0 : 11.5, center.getZ());
            assertEquals(
                    0.49,
                    base.toVector()
                            .distance(FurnitureManager.spanCenter(base, 0.5, true).toVector()),
                    1e-9);
        }
    }

    @Test
    void leavesEmitAtOneThirdRate() {
        int ordinary = 0;
        int leaves = 0;
        for (int tick = 0; tick < 60; tick++) {
            if (FurnitureManager.particleDue(tick, false)) ordinary++;
            if (FurnitureManager.particleDue(tick, true)) leaves++;
        }
        assertEquals(30, ordinary);
        assertEquals(10, leaves);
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

    @Test
    void sneakClickNeverPlacesFurniture() {
        assertEquals(BlockUse.CANCEL, FurnitureManager.blockUse(true, true, false));
        assertEquals(BlockUse.USE, FurnitureManager.blockUse(true, true, true));
        assertEquals(BlockUse.USE, FurnitureManager.blockUse(false, true, true));
        assertEquals(BlockUse.PASS, FurnitureManager.blockUse(false, true, false));
        assertEquals(BlockUse.PASS, FurnitureManager.blockUse(false, false, false));
        assertEquals(BlockUse.USE, FurnitureManager.blockUse(false, false, true));
        assertEquals(BlockUse.PLACE, FurnitureManager.blockUse(true, false, true));
        assertEquals(BlockUse.PLACE, FurnitureManager.blockUse(true, false, false));
    }

    @Test
    void onlyCreeperPlushiesHiss() {
        assertEquals(
                true, FurnitureManager.isCreeperPlush(HarborId.parse("furniture/creeper_plushie")));
        assertEquals(
                true,
                FurnitureManager.isCreeperPlush(HarborId.parse("furniture/large_creeper_plushie")));
        assertEquals(
                false, FurnitureManager.isCreeperPlush(HarborId.parse("furniture/other_plushie")));
        assertEquals(
                false, FurnitureManager.isCreeperPlush(HarborId.parse("decor/creeper_plushie")));
    }
}
