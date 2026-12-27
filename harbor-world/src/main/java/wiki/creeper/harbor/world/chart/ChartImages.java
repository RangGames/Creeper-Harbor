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
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.SeaLevel;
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
    private int generation;
    private final Map<RegionId, CompletableFuture<Integer>> surveying = new HashMap<>();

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
        int requested = ++generation;
        arts.clear();
        colors.clear();
        version++;
        var _ =
                kit.tasks()
                        .supplyAsync(this::readAll)
                        .thenAcceptAsync(
                                loaded -> {
                                    if (requested != generation) return;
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
                if (Files.isRegularFile(terrain) && sameWorld(e)) {
                    ChartTerrain.decode(Files.readAllBytes(terrain))
                            .filter(v -> v.matches(e.mask()))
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
        var existing = surveying.get(region.id());
        if (existing != null) return existing.copy();
        int sea = SeaLevel.aboveWater(world, kit.api().content().snapshot().single(Balance.TYPE));
        var request =
                ChartSurvey.run(kit.plugin(), world, region.mask(), sea)
                        .thenComposeAsync(
                                fresh -> kit.tasks().supplyAsync(() -> save(region, fresh)),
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
        surveying.put(region.id(), request);
        var _ =
                request.whenCompleteAsync(
                        (_, _) -> surveying.remove(region.id(), request), kit.tasks().main());
        return request.copy();
    }

    private boolean sameWorld(WorldIndex.Entry region) throws IOException {
        Path stamp = dir.resolve(fileName(region.id()) + ".world");
        if (!Files.exists(stamp)) return region.def().world().equals("harbor_main");
        return Files.readString(stamp).strip().equals(region.def().world());
    }

    private void replace(Path target, byte[] bytes) throws IOException {
        Path temp = Files.createTempFile(dir, "survey-", ".tmp");
        try {
            Files.write(temp, bytes);
            Files.move(
                    temp,
                    target,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Blocking: survey file and a preview of the drawn picture. */
    private ChartTerrain save(WorldIndex.Entry region, ChartTerrain terrain) {
        String name = fileName(region.id());
        try {
            Files.createDirectories(dir);
            Path destination = dir.resolve(name + ".terrain");
            if (Files.isRegularFile(destination) && sameWorld(region)) {
                var old = ChartTerrain.decode(Files.readAllBytes(destination));
                if (old.isPresent()) terrain = terrain.preserve(old.get());
            }
            if (terrain.surveyed() == 0) throw new IOException("측량할 지형이 없습니다");
            ChartArt.Art art = ChartArt.render(region, terrain);
            BufferedImage img =
                    new BufferedImage(ChartArt.SIZE, ChartArt.SIZE, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, ChartArt.SIZE, ChartArt.SIZE, art.rgb(), 0, ChartArt.SIZE);
            var png = new java.io.ByteArrayOutputStream();
            if (!ImageIO.write(img, "png", png)) throw new IOException("PNG 저장 실패");
            replace(dir.resolve(name + ".png"), png.toByteArray());
            replace(destination, terrain.encode());
            replace(
                    dir.resolve(name + ".world"),
                    region.def().world().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return terrain;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
