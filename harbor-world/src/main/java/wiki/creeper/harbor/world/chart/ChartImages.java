package wiki.creeper.harbor.world.chart;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import org.bukkit.World;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Chart pictures for the map renderer (proposed). Per region, in this order:
 *
 * <ol>
 *   <li>{@code plugins/Harbor-World/charts/<name>.custom.png} (128×128, hand-painted override)
 *   <li>{@link ChartArt} drawn from the survey {@code charts/<name>.terrain} (written by /harbor
 *       world chart survey, which also writes {@code <name>.png} to look at)
 *   <li>{@link ChartArt} without a survey (all water, grid, sub-areas, docks, frame, rose)
 * </ol>
 *
 * Files are read on a virtual thread at startup and after a survey; the picture cache lives on the
 * main thread. {@link #version()} goes up whenever a picture changes so renderers redraw.
 */
final class ChartImages {

    private final WorldKit kit;
    private final Path dir;
    private final Map<RegionId, ChartTerrain> terrains = new HashMap<>();
    private final Map<RegionId, int[]> custom = new HashMap<>();
    private final Map<RegionId, ChartArt.Art> arts = new HashMap<>();
    private final Map<RegionId, Color[]> colors = new HashMap<>();
    private int version;

    ChartImages(WorldKit kit) {
        this.kit = kit;
        this.dir = kit.plugin().getDataFolder().toPath().resolve("charts");
    }

    static String fileName(RegionId region) {
        return region.toString().replace(':', '_').replace('/', '_');
    }

    @org.jspecify.annotations.Nullable
    ChartTerrain terrain(RegionId id) {
        return terrains.get(id);
    }

    int version() {
        return version;
    }

    /** Main thread: drop drawn pictures (content reload may move bounds) and re-read files. */
    void reload() {
        arts.clear();
        colors.clear();
        version++;
        var _ =
                kit.tasks()
                        .supplyAsync(this::readAll)
                        .thenAcceptAsync(
                                loaded -> {
                                    terrains.clear();
                                    terrains.putAll(loaded.terrains());
                                    custom.clear();
                                    custom.putAll(loaded.custom());
                                    arts.clear();
                                    colors.clear();
                                    version++;
                                },
                                kit.tasks().main());
    }

    private record Loaded(Map<RegionId, ChartTerrain> terrains, Map<RegionId, int[]> custom) {}

    /** Blocking: every region's files. Unreadable files are skipped with a warning. */
    private Loaded readAll() {
        Map<RegionId, ChartTerrain> t = new HashMap<>();
        Map<RegionId, int[]> c = new HashMap<>();
        for (WorldIndex.Entry e : kit.index().regions()) {
            String name = fileName(e.id());
            Path terrain = dir.resolve(name + ".terrain");
            Path png = dir.resolve(name + ".custom.png");
            try {
                if (Files.isRegularFile(terrain)) {
                    ChartTerrain.decode(Files.readAllBytes(terrain))
                            .ifPresent(v -> t.put(e.id(), v));
                }
                if (Files.isRegularFile(png)) {
                    BufferedImage img = ImageIO.read(png.toFile());
                    if (img != null
                            && img.getWidth() == ChartArt.SIZE
                            && img.getHeight() == ChartArt.SIZE) {
                        c.put(
                                e.id(),
                                img.getRGB(
                                        0,
                                        0,
                                        ChartArt.SIZE,
                                        ChartArt.SIZE,
                                        null,
                                        0,
                                        ChartArt.SIZE));
                    } else {
                        kit.log().warn("해도 그림 {}은(는) 128×128 PNG여야 합니다", png.getFileName());
                    }
                }
            } catch (IOException | RuntimeException ex) {
                kit.log().warn("해도 파일을 읽지 못했습니다: {} ({})", name, String.valueOf(ex));
            }
        }
        return new Loaded(t, c);
    }

    /** Main thread: picture of a region (drawn once, then cached). */
    ChartArt.Art art(WorldIndex.Entry region) {
        return arts.computeIfAbsent(region.id(), id -> draw(region));
    }

    /** Main thread: the same picture as canvas colors (no allocation per redraw). */
    Color[] colors(WorldIndex.Entry region) {
        return colors.computeIfAbsent(
                region.id(),
                id -> {
                    int[] rgb = art(region).rgb();
                    Color[] out = new Color[rgb.length];
                    for (int i = 0; i < out.length; i++) {
                        out[i] = new Color(rgb[i]);
                    }
                    return out;
                });
    }

    private ChartArt.Art draw(WorldIndex.Entry region) {
        ChartArt.Art drawn = ChartArt.render(region, terrains.get(region.id()));
        int[] painted = custom.get(region.id());
        if (painted == null) {
            return drawn;
        }
        return drawn.withPixels(painted);
    }

    /**
     * Main thread: surveys the region's world, saves {@code <name>.terrain} and a preview PNG, and
     * swaps the picture. Completes on the main thread with the number of surveyed pixels.
     */
    CompletableFuture<Integer> survey(WorldIndex.Entry region, World world) {
        return ChartSurvey.run(kit.plugin(), world, region.mask())
                .thenComposeAsync(
                        terrain ->
                                kit.tasks()
                                        .supplyAsync(
                                                () -> {
                                                    save(region, terrain);
                                                    return terrain;
                                                }),
                        kit.tasks().main())
                .thenApplyAsync(
                        terrain -> {
                            terrains.put(region.id(), terrain);
                            arts.remove(region.id());
                            colors.remove(region.id());
                            version++;
                            return terrain.surveyed();
                        },
                        kit.tasks().main());
    }

    /** Blocking: survey file and a preview of the drawn picture. */
    private void save(WorldIndex.Entry region, ChartTerrain terrain) {
        String name = fileName(region.id());
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(name + ".terrain"), terrain.encode());
            ChartArt.Art art = ChartArt.render(region, terrain);
            BufferedImage img =
                    new BufferedImage(ChartArt.SIZE, ChartArt.SIZE, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, ChartArt.SIZE, ChartArt.SIZE, art.rgb(), 0, ChartArt.SIZE);
            ImageIO.write(img, "png", dir.resolve(name + ".png").toFile());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
