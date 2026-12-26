package wiki.creeper.harbor.collection.aquarium;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.collection.content.Box;
import wiki.creeper.harbor.collection.content.Point;

class TankWaterTest {
    private final TankWater volume =
            new TankWater(
                    Box.of(-4, 42, -74, 3, 45, -71),
                    (x, y, z) -> !(x == -2 && y == 43 && z == -74));

    @Test
    void bubblesInTheDeepHallAreWaterButCannotReplaceAWall() {
        assertTrue(AquariumStructures.matchesBlock(Material.WATER, Material.BUBBLE_COLUMN));
        assertTrue(AquariumStructures.matchesBlock(Material.WATER, Material.WATER));
        assertTrue(AquariumStructures.matchesBlock(Material.GLASS, Material.GLASS));
        assertFalse(AquariumStructures.matchesBlock(Material.GLASS, Material.BUBBLE_COLUMN));
        assertFalse(AquariumStructures.matchesBlock(Material.GLASS, Material.WATER));
        assertFalse(AquariumStructures.matchesBlock(Material.WATER, Material.AIR));
        assertFalse(TankWater.swimmable(Material.GLASS));
        assertFalse(TankWater.swimmable(Material.TUBE_CORAL_BLOCK));
    }

    @Test
    void aStraightSwimCannotCrossCoralEvenWhenBothEndpointsAreWet() {
        Point left = new Point(-3.5, 43.5, -73.5);
        Point right = new Point(2, 43.5, -73.5);
        assertTrue(volume.clear(left, left, 0.3));
        assertTrue(volume.clear(right, right, 0.3));
        assertFalse(volume.clear(left, right, 0.3));
        assertFalse(volume.clear(right, left, 0.3));
        assertTrue(volume.clear(left, new Point(-3, 44.8, -72), 0.3));
    }

    @Test
    void aquariumBoundsIncludeExactlyTheLastWaterBlockAndExcludeTheGlass() {
        var middle = new Point(1, 44.5, -72);
        assertTrue(volume.clear(middle, new Point(3.6, 45.6, -70.4), 0.3));
        assertFalse(volume.clear(middle, new Point(3.9, 45.6, -70.4), 0.3));
        assertFalse(volume.clear(middle, new Point(1, 46, -72), 0.3));
        assertFalse(volume.clear(middle, new Point(-1.5, 43.7, -72.8), 0.3));
    }
}
