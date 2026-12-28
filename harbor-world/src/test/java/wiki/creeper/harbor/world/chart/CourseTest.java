package wiki.creeper.harbor.world.chart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.RegionDef.Point;
import wiki.creeper.harbor.world.geo.Polygon;

class CourseTest {
    private final ChartMask mask =
            ChartMask.of(
                    new Polygon(
                            List.of(
                                    new Point(-32, -32),
                                    new Point(32, -32),
                                    new Point(32, 32),
                                    new Point(-32, 32))));

    @Test
    void unvisitedCoordinatesDisappearWhenNavigationEnds() {
        var preview = new Course(-35, 7, 3);
        var target = new Course(-50, 10, 1);
        assertNull(Course.visibleTarget(false, preview, null));
        assertEquals(target, Course.visibleTarget(false, preview, target));
        assertNull(Course.visibleTarget(false, preview, null));
        assertEquals(preview, Course.visibleTarget(true, preview, null));
        assertNull(Course.visibleTarget(true, null, null));
    }

    @Test
    void helmUsesMinecraftYaw() {
        var east = new Course(1, 0, -1);
        assertEquals("←", east.arrow(0, 0, 0));
        assertEquals("↑", east.arrow(0, 0, -90));
        assertEquals("→", east.arrow(0, 0, 180));
        assertEquals("↓", east.arrow(0, 0, 450));
        assertEquals("↗", new Course(-1, 1, -1).arrow(0, 0, 0));
    }

    @Test
    void approachFromOutside() {
        assertEquals(
                new Course(-24, 24, mask.cell(-2, 1)),
                Course.nearest(mask, null, null, new BitSet(), -500, 500));
    }

    @Test
    void skipDoesNotMarkChart() {
        var chart = ChartBits.empty(mask).mark(mask, mask.cell(-1, -1));
        var skip = new BitSet();
        skip.set(mask.cell(-2, -1));
        assertEquals(
                new Course(-8, 8, mask.cell(-1, 0)),
                Course.nearest(mask, null, chart, skip, -13, -5));
        assertEquals(1, chart.visited());
        skip.set(0, mask.size());
        assertNull(Course.nearest(mask, null, chart, skip, 0, 0));
    }

    @Test
    void surveyExcludesLand() {
        var data = new ChartTerrain.Builder(mask);
        data.land(12, 12, 70);
        assertEquals(
                new Course(-8, -24, mask.cell(-1, -2)),
                Course.nearest(mask, data.build(), null, new BitSet(), -22, -24));
    }

    @Test
    void finishedChartStops() {
        assertNull(Course.nearest(mask, null, ChartBits.filled(mask, 1, 0), new BitSet(), 0, 0));
    }
}
