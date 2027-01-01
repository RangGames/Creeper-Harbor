package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

class FurnitureLayoutTest {
    private static final double EPSILON = 1e-8;

    private record Cell(int x, int z) {}

    @Test
    void sixteenStepPiecesKeepIntermediateAngles() {
        var errors = new ValidationErrors();
        var yaml = "{id: furniture/clock, name: Clock, model: 'harbor:f/clock', rotation: 16}";
        var node = YamlNode.parse("clock.yml", new StringReader(yaml), errors).orElseThrow();
        var def = FurnitureDef.TYPE.parser().parse(node, new ParseContext());
        assertTrue(errors.isEmpty(), errors.format());
        assertEquals(16, def.rotation());
        for (int i = 0; i < 16; i++) {
            float yaw = 22.5f * i;
            assertEquals(yaw, FurniturePlacement.snap(yaw + 3, def.rotation()));
        }
    }

    @Test
    void everyCatalogPieceCanBePlacedAndRecoveredInEightDirections() {
        var errors = new ValidationErrors();
        var file = Path.of("../content/furniture/furniture.yml");
        var nodes = YamlNode.read(file, file.toString(), errors).orElseThrow().asList();
        assertFalse(nodes.isEmpty());
        for (var node : nodes) {
            var def = FurnitureDef.TYPE.parser().parse(node, new ParseContext());
            assertEquals(
                    node.integer("rotation", 8) == 16 ? 16 : 8,
                    def.rotation(),
                    def.id().toString());
            for (int yaw = 0; yaw < 360; yaw += 45) {
                String hint = def.id() + " at " + yaw;
                assertEquals(
                        (float) yaw, FurniturePlacement.snap(yaw - 360f, def.rotation()), hint);
                // Cross chunk boundaries and both signs of the block coordinates.
                var base = new Location(null, -0.5, 64, 15.5, yaw, 0);
                var center = FurniturePlacement.spanCenter(base, def);
                assertEquals((float) yaw, center.getYaw(), hint);
                assertEquals(64.0, center.getY(), EPSILON, hint);
                checkCenter(base, center, def, hint);
                var cells = occupied(base, center, def, hint);
                assertTrue(cells.contains(new Cell(0, 0)), hint);
                checkShape(cells, def, yaw, hint);

                // Only the center and saved facing are available after an entity reload.
                var restored =
                        new Location(null, center.getX(), center.getY(), center.getZ(), yaw, 0);
                assertEquals(cells, occupied(base, restored, def, hint), hint);
                if (def.seat() != null) checkSeats(center, def, hint);
            }
        }
        assertTrue(errors.isEmpty(), errors.format());
    }

    private static void checkCenter(Location base, Location center, FurnitureDef def, String hint) {
        double yaw = Math.toRadians(base.getYaw());
        double dx = center.getX() - base.getX();
        double dz = center.getZ() - base.getZ();
        double shift = def.spanShift();
        if (def.solid() && def.span() % 2 == 0 && base.getYaw() % 90 == 0) shift -= 0.01;
        // Even solid spans may retain the small nudge used to keep the origin inside the block.
        double tolerance =
                def.solid() && def.span() % 2 == 0 && base.getYaw() % 90 != 0
                        ? 0.01 + EPSILON
                        : EPSILON;
        assertEquals(shift, dx * Math.cos(yaw) + dz * Math.sin(yaw), tolerance, hint);
        assertEquals(0.0, dz * Math.cos(yaw) - dx * Math.sin(yaw), EPSILON, hint);
    }

    private static Set<Cell> occupied(
            Location base, Location center, FurnitureDef def, String hint) {
        var cells = new HashSet<Cell>();
        for (Location spot : FurniturePlacement.positions(center, def)) {
            assertEquals(base.getBlockY(), spot.getBlockY(), hint);
            assertTrue(
                    cells.add(
                            new Cell(
                                    spot.getBlockX() - base.getBlockX(),
                                    spot.getBlockZ() - base.getBlockZ())),
                    hint);
        }
        return cells;
    }

    private static void checkShape(Set<Cell> cells, FurnitureDef def, int yaw, String hint) {
        if (def.footprint() > 1) {
            int radius = def.footprint() / 2;
            assertEquals(def.footprint() * def.footprint(), cells.size(), hint);
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    assertTrue(cells.contains(new Cell(x, z)), hint);
            return;
        }
        boolean bed = def.solid() && def.lie() != null;
        int x = (int) Math.round(Math.cos(Math.toRadians(yaw)));
        int z = (int) Math.round(Math.sin(Math.toRadians(yaw)));
        if (yaw % 90 == 0) {
            int depth = bed ? 1 : 0;
            var expected = new HashSet<Cell>();
            for (int width = 0; width < def.span(); width++) {
                for (int row = -depth; row <= depth; row++) {
                    expected.add(new Cell(width * x - row * z, width * z + row * x));
                }
            }
            assertEquals(expected, cells, hint);
        } else if (bed) {
            if (def.span() == 2) assertEquals(8, cells.size(), hint);
            if (def.span() == 1) assertEquals(3, cells.size(), hint);
            assertTrue(cells.contains(new Cell(-z, x)), hint);
            assertTrue(cells.contains(new Cell(z, -x)), hint);
        } else {
            if (def.span() == 5) assertEquals(4, cells.size(), hint);
            if (def.span() <= 2) assertEquals(def.span(), cells.size(), hint);
            for (int i = 0; i < cells.size(); i++)
                assertTrue(cells.contains(new Cell(i * x, i * z)), hint);
        }
    }

    private static void checkSeats(Location center, FurnitureDef def, String hint) {
        double yaw = Math.toRadians(center.getYaw());
        for (int i = 0; i < def.seats(); i++) {
            var spot = FurnitureSeats.seatSpot(center, def, i);
            double offset = (i - (def.seats() - 1) / 2.0) * def.seatSpacing();
            assertEquals(center.getX() + Math.cos(yaw) * offset, spot.getX(), EPSILON, hint);
            assertEquals(center.getZ() + Math.sin(yaw) * offset, spot.getZ(), EPSILON, hint);
            assertEquals(center.getY(), spot.getY(), EPSILON, hint);
        }
    }
}
