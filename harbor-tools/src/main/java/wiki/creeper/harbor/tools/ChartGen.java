package wiki.creeper.harbor.tools;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.world.chart.ChartArt;
import wiki.creeper.harbor.world.chart.ChartTerrain;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Sea chart pictures (해도 이미지, proposed nautical style; see World ChartArt) and the chart item
 * icons. Reproducible from the repository: {@code ./gradlew chartImages}.
 *
 * <ul>
 *   <li>{@code models-src/chart/<region>.png}: the 128×128 map picture of every region exactly as
 *       the server draws it (everything revealed). With a survey folder (the server's {@code
 *       plugins/Harbor-World/charts}), the surveyed coast and depths are used; without one, the
 *       picture has no land (region bounds are still rectangles before the map is final)
 *   <li>{@code models-src/pack/assets/harbor/{items,models/item,textures/item}/tool/}: 16×16 item
 *       icons for item/tool/sea_chart and item/tool/treasure_map (model harbor:tool/…), pixel art
 *       kept as text below. Copy them into the server pack like the other models-src output
 * </ul>
 */
final class ChartGen {

    private ChartGen() {}

    static int run(Path contentDir, Path modelsSrc, @Nullable Path surveys, PrintStream out)
            throws IOException {
        Result<ContentSnapshot, ValidationErrors> loaded = HarborTools.loader().load(contentDir);
        if (!(loaded instanceof Result.Ok<ContentSnapshot, ValidationErrors>(ContentSnapshot s))) {
            throw new IllegalStateException("콘텐츠 오류가 있어 해도를 그릴 수 없습니다 (validateContent)");
        }
        WorldIndex index = WorldIndex.build(s);
        Path charts = modelsSrc.resolve("chart");
        Files.createDirectories(charts);
        int n = 0;
        for (WorldIndex.Entry e : index.regions()) {
            String name = e.id().toString().replace(':', '_').replace('/', '_');
            ChartTerrain terrain = null;
            if (surveys != null && Files.isRegularFile(surveys.resolve(name + ".terrain"))) {
                terrain =
                        ChartTerrain.decode(Files.readAllBytes(surveys.resolve(name + ".terrain")))
                                .filter(t -> t.matches(e.mask()))
                                .orElse(null);
                if (terrain == null) {
                    out.println("  " + name + ": 측량 파일이 지금 지역 경계와 맞지 않아 쓰지 않습니다");
                }
            }
            ChartArt.Art art = ChartArt.render(e, terrain);
            BufferedImage img =
                    new BufferedImage(ChartArt.SIZE, ChartArt.SIZE, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, ChartArt.SIZE, ChartArt.SIZE, art.rgb(), 0, ChartArt.SIZE);
            ImageIO.write(img, "png", charts.resolve(name + ".png").toFile());
            n++;
        }
        Path assets = modelsSrc.resolve("pack/assets/harbor");
        icon(assets, "sea_chart", SEA_CHART);
        icon(assets, "treasure_map", TREASURE_MAP);
        return n;
    }

    /** Icon palette: one character per pixel, '.' is transparent. */
    private static final Map<Character, Integer> PALETTE =
            Map.ofEntries(
                    Map.entry('k', 0xFF3C2A1A), // outline
                    Map.entry('w', 0xFF5C4026), // roller dark
                    Map.entry('W', 0xFF8C623A), // roller light
                    Map.entry('p', 0xFFECDCAA), // parchment
                    Map.entry('P', 0xFFCDB884), // parchment shade
                    Map.entry('b', 0xFF5884BA), // sea
                    Map.entry('B', 0xFF40649A), // deep sea
                    Map.entry('l', 0xFFDEC882), // land
                    Map.entry('c', 0xFF785A37), // coast / path
                    Map.entry('r', 0xFFB43228)); // route / X

    /** Unrolled sea chart on two wooden rollers: two coasts, deep water, a dotted red route. */
    static final String[] SEA_CHART = {
        "................",
        ".kWWWWWWWWWWWWk.",
        ".kwwwwwwwwwwwwk.",
        "..kbbbbbbbbllk..",
        "..kbrbbbbbcllk..",
        "..kbbrbBbbclPk..",
        "..kbbbrbBbcllk..",
        "..kclbbrbBbclk..",
        "..kllcbbrbbbck..",
        "..klllcbbrbbbk..",
        "..kPllcbbbrbbk..",
        "..kbbbbbBbbbbk..",
        "..kbbbbbbbbBbk..",
        ".kwwwwwwwwwwwwk.",
        ".kWWWWWWWWWWWWk.",
        "................"
    };

    /** Torn old map with a dashed path to a red X. */
    static final String[] TREASURE_MAP = {
        "................",
        "...kkkkkkkkkk...",
        "..kppppppPpppk..",
        ".kpppPppppppppk.",
        ".kppcpcpppppppk.",
        ".kpppppcppppPpk.",
        "..kpPpppcpppppk.",
        "..kpppppppcpppk.",
        "..kppppppppcppk.",
        ".kppppppprppprk.",
        ".kppPppppprprpk.",
        "..kppppppprppk..",
        "..kpppPpprprpk..",
        "..kppppprppprk..",
        "...kkkkkkkkkk...",
        "................"
    };

    private static void icon(Path assets, String name, String[] rows) throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        if (rows.length != 16) {
            throw new IllegalStateException(name + ": 16줄이어야 합니다");
        }
        for (int y = 0; y < 16; y++) {
            if (rows[y].length() != 16) {
                throw new IllegalStateException(name + " " + y + "번째 줄: 16칸이어야 합니다");
            }
            for (int x = 0; x < 16; x++) {
                char c = rows[y].charAt(x);
                Integer argb = PALETTE.get(c);
                img.setRGB(x, y, argb == null ? 0 : argb);
            }
        }
        Path texture = assets.resolve("textures/item/tool/" + name + ".png");
        Files.createDirectories(texture.getParent());
        ImageIO.write(img, "png", texture.toFile());
        Path model = assets.resolve("models/item/tool/" + name + ".json");
        Files.createDirectories(model.getParent());
        Files.writeString(
                model,
                "{\n  \"parent\": \"minecraft:item/generated\",\n  \"textures\": {\n"
                        + "    \"layer0\": \"harbor:item/tool/"
                        + name
                        + "\"\n  }\n}\n",
                StandardCharsets.UTF_8);
        Path item = assets.resolve("items/tool/" + name + ".json");
        Files.createDirectories(item.getParent());
        Files.writeString(
                item,
                "{\n  \"model\": {\n    \"type\": \"minecraft:model\",\n"
                        + "    \"model\": \"harbor:item/tool/"
                        + name
                        + "\"\n  }\n}\n",
                StandardCharsets.UTF_8);
    }
}
