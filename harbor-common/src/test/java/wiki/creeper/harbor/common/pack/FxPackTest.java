package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Shader pack files: present, listed, valid JSON, and every reference resolves. */
class FxPackTest {

    /** Vanilla includes the shaders may use. */
    private static final Set<String> VANILLA_INCLUDES =
            Set.of(
                    "minecraft:fog.glsl",
                    "minecraft:sample_lightmap.glsl",
                    "minecraft:globals.glsl",
                    "minecraft:dynamictransforms.glsl",
                    "minecraft:projection.glsl",
                    "minecraft:oit.glsl",
                    "minecraft:light.glsl");

    private static String text(Map<String, byte[]> files, String path) {
        byte[] b = files.get(path);
        assertTrue(b != null && b.length > 0, path);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static int[] glyphTable(String source, String name) {
        Matcher table =
                Pattern.compile("const int " + name + "\\[\\d+\\] = int\\[\\d+\\]\\(([^)]*)\\)")
                        .matcher(source);
        assertTrue(table.find(), name);
        return Arrays.stream(table.group(1).split(","))
                .map(String::strip)
                .mapToInt(Integer::parseInt)
                .toArray();
    }

    @Test
    void glyphEdgesMatchTheFontAndResetAtEachWord() {
        Map<String, byte[]> files = FxPack.files();
        String dir = "assets/harbor/shaders/include/";
        String pixels = text(files, dir + "fx_hud_pixel.glsl");
        int[] advances = glyphTable(pixels, "UI_ADV");
        Matcher space = Pattern.compile("const int UI_SPACE_ADV = (\\d+);").matcher(pixels);
        assertTrue(space.find());
        int gap = Integer.parseInt(space.group(1));
        for (String key : new String[] {"PR_WORD", "HUD_LABEL"}) {
            String src =
                    text(
                            files,
                            dir
                                    + (key.equals("PR_WORD")
                                            ? "fx_boss_prompt.glsl"
                                            : "fx_hud_kit.glsl"));
            int[] offsets = glyphTable(src, key + "_AT");
            int[] codes = glyphTable(src, key + "_CODES");
            int[] edges = glyphTable(src, key + "_ENDS");
            assertEquals(0, offsets[0]);
            assertEquals(codes.length, offsets[offsets.length - 1]);
            assertEquals(codes.length, edges.length);
            for (int word = 0; word + 1 < offsets.length; word++) {
                assertTrue(offsets[word + 1] > offsets[word]);
                int x = 0;
                for (int i = offsets[word]; i < offsets[word + 1]; i++) {
                    x += codes[i] == -1 ? gap : advances[codes[i]];
                    assertEquals(x, edges[i], key + " glyph " + i);
                }
            }
        }
    }

    @Test
    void sharedChainsFinishWithoutAFullScreenCopy() {
        Map<String, byte[]> files = FxPack.files();
        for (String name : new String[] {"fx", "fx_lite"}) {
            var json =
                    JsonParser.parseString(
                                    text(files, "assets/harbor/post_effect/" + name + ".json"))
                            .getAsJsonObject();
            var passes = json.getAsJsonArray("passes");
            var overlay = passes.get(passes.size() - 1).getAsJsonObject();
            assertEquals("harbor:post/fx_overlay", overlay.get("fragment_shader").getAsString());
            assertEquals("minecraft:main", overlay.get("output").getAsString());
            Set<String> ready = new TreeSet<>(Set.of("minecraft:main", "bus_prev"));
            for (JsonElement item : passes) {
                var pass = item.getAsJsonObject();
                String output = pass.get("output").getAsString();
                for (JsonElement obj : pass.getAsJsonArray("inputs")) {
                    var input = obj.getAsJsonObject();
                    if (!input.has("target")) continue;
                    String target = input.get("target").getAsString();
                    assertTrue(
                            ready.contains(target),
                            name + " reads " + target + " before it is ready");
                    assertTrue(!output.equals(target), name + " overwrites an input " + target);
                }
                ready.add(output);
            }
        }
    }

    @Test
    void itemGlintKeepsTextureCoverageInBothTransparencyPasses() {
        String item = text(FxPack.files(), "assets/minecraft/shaders/core/item.fsh");
        assertTrue(item.contains("executeAlphaOnlyPhase(gl_FragCoord.z, color.a)"));
        assertTrue(item.contains("sampleColorForAccumulation(color)"));
        assertTrue(item.contains("texture(GlintSampler, texCoordGlint)"));
        assertTrue(
                item.lines()
                        .noneMatch(
                                line -> line.contains("color.a") && line.contains("GlintAlpha")));
    }

    @Test
    void bloomNeverUsesTheTintedMenuBlur() {
        Map<String, byte[]> files = FxPack.files();
        String full = text(files, "assets/harbor/post_effect/fx.json");
        assertTrue(!full.contains("minecraft:post/box_blur"));
        assertEquals(4, full.lines().filter(line -> line.contains("harbor:post/fx_blur")).count());
        assertTrue(
                !text(files, "assets/harbor/post_effect/fx_lite.json")
                        .contains("harbor:post/fx_blur"));
    }

    @Test
    void workshopAndLegacyHeadModelsResolveParticleTextures() {
        Map<String, byte[]> files = FxPack.files();
        for (String suffix : new String[] {"", "_flash", "_win"}) {
            String model = "assets/harbor/models/item/forge/workshop" + suffix + ".json";
            JsonObject textures =
                    JsonParser.parseString(new String(files.get(model), StandardCharsets.UTF_8))
                            .getAsJsonObject()
                            .getAsJsonObject("textures");
            assertEquals("#wall", textures.get("particle").getAsString(), model);
            String wall = textures.get("wall").getAsString();
            assertEquals("harbor:item/forge/workshop" + suffix, wall);
            assertTrue(files.containsKey("assets/harbor/textures/" + wall.substring(7) + ".png"));
        }
        // ModelEngine's eight legacy player-head display transforms still inherit builtin/entity.
        String legacy = "assets/minecraft/models/builtin/entity.json";
        JsonObject parent =
                JsonParser.parseString(new String(files.get(legacy), StandardCharsets.UTF_8))
                        .getAsJsonObject();
        assertEquals(Set.of("textures"), parent.keySet());
        assertEquals(
                "minecraft:block/soul_sand",
                parent.getAsJsonObject("textures").get("particle").getAsString());
    }

    @Test
    void everyFileIsThere() {
        Map<String, byte[]> files = FxPack.files();
        for (String path : FxPack.FILES) {
            text(files, path);
        }
        assertTrue(files.containsKey(FxPack.FONT_FILE));
        assertTrue(files.containsKey(FxPack.TEXTURE_FILE));
    }

    @Test
    void postEffectPassesPointAtShippedShaders() {
        for (String name : new String[] {"fx", "fx_lite"}) {
            checkPostEffect(name);
        }
    }

    /** The lite chain (bloom off in /설정) skips the bloom passes and feeds a black Bloom input. */
    @Test
    void liteChainHasNoBloomPasses() {
        Map<String, byte[]> files = FxPack.files();
        JsonObject lite =
                JsonParser.parseString(text(files, "assets/harbor/post_effect/fx_lite.json"))
                        .getAsJsonObject();
        Set<String> written = new TreeSet<>(Set.of("minecraft:main"));
        Set<String> declared = lite.getAsJsonObject("targets").keySet();
        boolean screen = false;
        for (JsonElement pass : lite.getAsJsonArray("passes")) {
            JsonObject p = pass.getAsJsonObject();
            String frag = p.get("fragment_shader").getAsString();
            assertTrue(
                    !frag.equals("minecraft:post/box_blur")
                            && !frag.equals("harbor:post/fx_bright"),
                    frag);
            for (JsonElement in : p.getAsJsonArray("inputs")) {
                JsonObject i = in.getAsJsonObject();
                if (!i.has("target")) {
                    continue;
                }
                String target = i.get("target").getAsString();
                assertTrue(target.equals("minecraft:main") || declared.contains(target), target);
                boolean persistent =
                        declared.contains(target)
                                && lite.getAsJsonObject("targets")
                                        .getAsJsonObject(target)
                                        .has("persistent");
                assertTrue(written.contains(target) || persistent, frag + " reads " + target);
                if (i.get("sampler_name").getAsString().equals("Bloom")) {
                    assertEquals("bloom_black", target, frag);
                    screen = true;
                }
            }
            written.add(p.get("output").getAsString());
        }
        assertTrue(screen);
    }

    private static void checkPostEffect(String name) {
        Map<String, byte[]> files = FxPack.files();
        JsonObject post =
                JsonParser.parseString(text(files, "assets/harbor/post_effect/" + name + ".json"))
                        .getAsJsonObject();
        for (JsonElement pass : post.getAsJsonArray("passes")) {
            JsonObject p = pass.getAsJsonObject();
            String frag = p.get("fragment_shader").getAsString();
            if (frag.startsWith("harbor:")) {
                String path = "assets/harbor/shaders/" + frag.substring(7) + ".fsh";
                assertTrue(files.containsKey(path), frag);
            }
            String vert = p.get("vertex_shader").getAsString();
            if (vert.startsWith("harbor:")) {
                String path = "assets/harbor/shaders/" + vert.substring(7) + ".vsh";
                assertTrue(files.containsKey(path), vert);
            }
            for (JsonElement in : p.getAsJsonArray("inputs")) {
                JsonObject i = in.getAsJsonObject();
                if (i.has("location")) {
                    String loc = i.get("location").getAsString();
                    assertTrue(loc.startsWith("harbor:"), loc);
                    String path = "assets/harbor/textures/effect/" + loc.substring(7) + ".png";
                    assertTrue(files.containsKey(path), loc);
                }
            }
        }
        JsonObject targets = post.getAsJsonObject("targets");
        assertTrue(targets.getAsJsonObject("bus_prev").get("persistent").getAsBoolean());
    }

    @Test
    void indexListsEveryResourceFile() throws IOException {
        Path root = Path.of("src/main/resources/harbor-pack");
        Set<String> onDisk = new TreeSet<>();
        try (var walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.equals("index.txt"))
                    .forEach(onDisk::add);
        }
        assertEquals(onDisk, new TreeSet<>(FxPack.FILES), "harbor-pack/index.txt");
    }

    @Test
    void includesResolve() {
        Map<String, byte[]> files = FxPack.files();
        Pattern include = Pattern.compile("#include <([a-z0-9_]+):([^>]+)>");
        for (String path : FxPack.FILES) {
            if (path.endsWith(".json") || path.endsWith(".png")) {
                continue;
            }
            Matcher m = include.matcher(text(files, path));
            while (m.find()) {
                String ns = m.group(1);
                String ref = ns + ":" + m.group(2);
                if (ns.equals("minecraft")) {
                    assertTrue(VANILLA_INCLUDES.contains(ref), path + " → " + ref);
                } else {
                    String file = "assets/" + ns + "/shaders/include/" + m.group(2);
                    assertTrue(files.containsKey(file), path + " → " + ref);
                }
            }
        }
    }

    /**
     * Every sampler a pass's shaders declare (through their includes) is bound by the pass, and the
     * pass binds nothing else. The client refuses the whole post chain otherwise ("Unable to find
     * shader defined uniform"), the pack fails to load and the player is disconnected.
     */
    @Test
    void passesBindExactlyTheSamplersTheirShadersDeclare() {
        Map<String, byte[]> files = FxPack.files();
        for (String name : new String[] {"fx", "fx_lite"}) {
            JsonObject post =
                    JsonParser.parseString(
                                    text(files, "assets/harbor/post_effect/" + name + ".json"))
                            .getAsJsonObject();
            for (JsonElement pass : post.getAsJsonArray("passes")) {
                JsonObject p = pass.getAsJsonObject();
                String frag = p.get("fragment_shader").getAsString();
                String vert = p.get("vertex_shader").getAsString();
                if (!frag.startsWith("harbor:")) {
                    continue;
                }
                Set<String> declared = new TreeSet<>();
                samplers(
                        files,
                        "assets/harbor/shaders/" + frag.substring(7) + ".fsh",
                        declared,
                        new TreeSet<>());
                if (vert.startsWith("harbor:")) {
                    samplers(
                            files,
                            "assets/harbor/shaders/" + vert.substring(7) + ".vsh",
                            declared,
                            new TreeSet<>());
                }
                Set<String> bound = new TreeSet<>();
                for (JsonElement in : p.getAsJsonArray("inputs")) {
                    bound.add(in.getAsJsonObject().get("sampler_name").getAsString() + "Sampler");
                }
                assertEquals(declared, bound, name + ".json " + frag);
            }
        }
    }

    private static void samplers(
            Map<String, byte[]> files, String path, Set<String> out, Set<String> seen) {
        if (!seen.add(path)) {
            return;
        }
        String src = text(files, path);
        Matcher s = Pattern.compile("(?m)^\\s*uniform\\s+sampler2D\\s+(\\w+)\\s*;").matcher(src);
        while (s.find()) {
            out.add(s.group(1));
        }
        Matcher m = Pattern.compile("#include <harbor:([^>]+)>").matcher(src);
        while (m.find()) {
            samplers(files, "assets/harbor/shaders/include/" + m.group(1), out, seen);
        }
    }

    @Test
    void textShadersCarryTheBus() {
        Map<String, byte[]> files = FxPack.files();
        assertTrue(
                text(files, "assets/minecraft/shaders/core/text.vsh").contains("harborBus = 1.0"));
        assertTrue(
                text(files, "assets/minecraft/shaders/core/text.fsh").contains("harborBus > 0.5"));
    }

    @Test
    void fontIsOneGlyphOnAWhitePixel() throws IOException {
        Map<String, byte[]> files = FxPack.files();
        JsonObject font = JsonParser.parseString(text(files, FxPack.FONT_FILE)).getAsJsonObject();
        JsonObject provider = font.getAsJsonArray("providers").get(0).getAsJsonObject();
        assertEquals("", provider.getAsJsonArray("chars").get(0).getAsString());
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(files.get(FxPack.TEXTURE_FILE)));
        assertEquals(1, img.getWidth());
        assertEquals(0xFFFFFFFF, img.getRGB(0, 0));
    }
}
