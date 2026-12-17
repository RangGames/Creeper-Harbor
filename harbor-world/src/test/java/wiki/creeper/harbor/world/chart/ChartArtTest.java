package wiki.creeper.harbor.world.chart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.fishing.content.FishingContent;
import wiki.creeper.harbor.world.content.WorldContent;
import wiki.creeper.harbor.world.region.WorldIndex;

/** Chart picture from a synthetic survey: an island in the middle of the harbor region. */
class ChartArtTest {

    private static WorldIndex.Entry harbor() {
        Path dir = Path.of("..", "content");
        assumeTrue(Files.isDirectory(dir), "content 폴더가 없습니다");
        ContentLoader loader = new ContentLoader();
        CoreContent.register(loader);
        FishingContent.TYPES.forEach(loader::register);
        WorldContent.TYPES.forEach(loader::register);
        Result<ContentSnapshot, ValidationErrors> result = loader.load(dir);
        assumeTrue(result instanceof Result.Ok, "콘텐츠 오류");
        ContentSnapshot snapshot = ((Result.Ok<ContentSnapshot, ValidationErrors>) result).value();
        return WorldIndex.build(snapshot).regions().stream()
                .filter(e -> e.id().toString().endsWith("region/harbor"))
                .findFirst()
                .orElseThrow();
    }

    private static ChartTerrain island(ChartMask mask) {
        ChartTerrain.Builder b = new ChartTerrain.Builder(mask);
        for (int py = 0; py < ChartTerrain.SIZE; py++) {
            for (int px = 0; px < ChartTerrain.SIZE; px++) {
                double r = Math.hypot(px - 64, py - 64);
                if (r < 20) {
                    b.land(px, py, (int) (20 - r));
                } else {
                    b.water(px, py, (int) ((r - 20) * 0.8));
                }
            }
        }
        return b.build();
    }

    @Test
    void transferPreviewUsesOnlyThisViewersExploration() {
        WorldIndex.Entry e = harbor();
        ChartMask mask = e.mask();
        ChartArt.Art art = ChartArt.render(e, island(mask));
        ChartBits empty = ChartBits.empty(mask);
        int x = 68;
        int y = 60;
        int i = y * ChartArt.SIZE + x;
        int[] hidden = art.preview(mask, empty);
        assertEquals(ChartArt.fog(x, y), hidden[i]);
        assertEquals(art.at(0, 50), hidden[50 * ChartArt.SIZE]);
        ChartBits explored = empty.mark(mask, ChartArt.cell(mask, x, y));
        assertEquals(art.at(x, y), art.preview(mask, explored)[i]);
        assertEquals(ChartArt.fog(x, y), art.preview(mask, empty)[i]);
    }

    @Test
    void drawsLandCoastWaterAndFrame() throws Exception {
        WorldIndex.Entry e = harbor();
        ChartTerrain terrain = island(e.mask());
        ChartTerrain decoded = ChartTerrain.decode(terrain.encode()).orElseThrow();
        assertTrue(decoded.matches(e.mask()));
        assertEquals(terrain.surveyed(), decoded.surveyed());

        ChartArt.Art art = ChartArt.render(e, decoded);
        assertEquals(
                ChartArt.SAND_DARK, art.at(64 + 4, 64 - 4)); // island top (clear of station marks)
        assertEquals(
                ChartArt.WOOD_DARK, art.at(64 + 19, 64)); // coastline (east, clear of dock marks)
        assertEquals(ChartArt.SHOAL, art.at(64 + 21, 64 + 1)); // shoal next to the coast
        assertEquals(ChartArt.WOOD_DARK, art.at(0, 50)); // neat line
        assertTrue(art.isFixed(0, 50));
        assertTrue(!art.isFixed(64 + 4, 64 - 4));
        // Without a survey the same spot is open water
        assertNotEquals(ChartArt.SAND_DARK, ChartArt.render(e, null).at(64 + 4, 64 - 4));

        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 128, 128, art.rgb(), 0, 128);
        Path out = Path.of("build", "chart-test", "island.png");
        Files.createDirectories(out.getParent());
        ImageIO.write(img, "png", out.toFile());
    }
}
