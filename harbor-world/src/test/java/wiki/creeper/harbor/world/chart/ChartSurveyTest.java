package wiki.creeper.harbor.world.chart;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.RegionDef.Point;
import wiki.creeper.harbor.world.geo.Polygon;

class ChartSurveyTest {
    private static ChartMask area(int x) {
        return ChartMask.of(
                new Polygon(
                        List.of(
                                new Point(x, -3010),
                                new Point(x + 1175, -3010),
                                new Point(x + 1175, -1902),
                                new Point(x, -1902))));
    }

    @Test
    void fogUsesSurveyCentersEvenForNegativeAndPartialChunks() {
        ChartMask mask = area(-511);
        for (int y = 0; y < 128; y++) {
            int cz = mask.originZ() + ((2 * y + 1) * mask.depth()) / 256;
            for (int x = 0; x < 128; x++) {
                int cx = mask.originX() + ((2 * x + 1) * mask.width()) / 256;
                assertEquals(mask.cell(cx, cz), ChartArt.cell(mask, x, y));
            }
        }
    }

    @Test
    void resurveyPreservesSkippedCellsOnlyWhenBoundsMatch() {
        ChartMask mask = area(-511);
        var old = new ChartTerrain.Builder(mask);
        old.land(0, 0, 4);
        old.water(127, 127, 31);
        var update = new ChartTerrain.Builder(mask);
        update.land(127, 127, 2);
        update.water(65, 77, 7);
        var merged = update.build().preserve(old.build());
        assertEquals(3, merged.surveyed());
        assertEquals(ChartTerrain.LAND, merged.kind(0, 0));
        assertEquals(4, merged.value(0, 0));
        assertEquals(ChartTerrain.LAND, merged.kind(127, 127));
        assertEquals(2, merged.value(127, 127));
        assertEquals(ChartTerrain.WATER, merged.kind(65, 77));
        assertEquals(0, new ChartTerrain.Builder(area(-495)).build().preserve(merged).surveyed());
        assertEquals(2, update.build().surveyed());
    }
}
