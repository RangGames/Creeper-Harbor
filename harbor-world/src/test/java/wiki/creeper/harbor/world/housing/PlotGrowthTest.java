package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;

class PlotGrowthTest {
    private record Point(int x, int z) {}

    private final PlotInfo plot =
            new PlotInfo(
                    0,
                    UUID.randomUUID(),
                    "owner",
                    0,
                    0,
                    32,
                    "",
                    VisitPolicy.PUBLIC,
                    0,
                    "harbor_homes",
                    -16,
                    -16,
                    15,
                    15,
                    0,
                    64,
                    0,
                    0,
                    Set.of());

    private boolean inside(Point p) {
        return plot.contains(plot.world(), p.x(), p.z());
    }

    @Test
    void scatterKeepsEdgesButExcludesRoadsAndNextPlot() {
        var edges = List.of(new Point(-16, -16), new Point(15, 15));
        var changes = new ArrayList<>(edges);
        changes.addAll(
                List.of(
                        new Point(-17, 0),
                        new Point(16, 0),
                        new Point(0, -17),
                        new Point(0, 16),
                        new Point(24, 0)));
        assertTrue(PlotProtection.constrainGrowth(changes, false, this::inside));
        assertEquals(edges, changes);
    }

    @Test
    void rejectScatterWithNoLegalChanges() {
        var changes = new ArrayList<>(List.of(new Point(-17, 15)));
        assertFalse(PlotProtection.constrainGrowth(changes, false, this::inside));
        assertTrue(changes.isEmpty());
    }

    @Test
    void treesAreAllOrNothing() {
        var tree = List.of(new Point(15, 0), new Point(16, 0));
        assertFalse(PlotProtection.constrainGrowth(tree, true, this::inside));
        assertTrue(PlotProtection.constrainGrowth(List.of(new Point(15, 0)), true, this::inside));
    }
}
