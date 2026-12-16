package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Zopfli (zip entries, PNG data) and the Ogg re-encoding step of the pack build. */
class PackCompressionTest {

    private static byte[] text() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            b.append(
                            "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"harbor:item/")
                    .append(i % 37)
                    .append("\"},\"n\":")
                    .append(i * 7 % 101)
                    .append("}\n");
        }
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] inflate(byte[] data, boolean raw, int size) throws DataFormatException {
        Inflater inflater = new Inflater(raw);
        try {
            inflater.setInput(data);
            byte[] out = new byte[size + 1];
            int n = 0;
            while (!inflater.finished() && n < out.length) {
                int read = inflater.inflate(out, n, out.length - n);
                if (read == 0 && inflater.needsInput()) {
                    break;
                }
                n += read;
            }
            assertTrue(inflater.finished());
            return java.util.Arrays.copyOf(out, n);
        } finally {
            inflater.end();
        }
    }

    @Test
    void zopfliStreamsInflateBackAndAreNotLarger() throws Exception {
        byte[] data = text();
        ZopfliDeflate z = new ZopfliDeflate(5, null);
        byte[] raw = z.raw(data);
        byte[] zlib = z.zlib(data);
        assertArrayEquals(data, inflate(raw, true, data.length));
        assertArrayEquals(data, inflate(zlib, false, data.length));
        assertTrue(raw.length <= ZopfliDeflate.deflate9(data, false).length);
        assertTrue(zlib.length <= ZopfliDeflate.deflate9(data, true).length);
    }

    @Test
    void zopfliCacheIsReusedAndPruned(@TempDir Path dir) throws Exception {
        byte[] data = text();
        ZopfliDeflate first = new ZopfliDeflate(3, dir);
        byte[] a = first.raw(data);
        List<Path> cached;
        try (Stream<Path> files = Files.walk(dir)) {
            cached = files.filter(f -> f.toString().endsWith(".bin")).toList();
        }
        assertEquals(1, cached.size());
        ZopfliDeflate second = new ZopfliDeflate(3, dir);
        assertArrayEquals(a, second.raw(data));
        // A build that did not use the entry drops it
        new ZopfliDeflate(3, dir).pruneCache();
        assertTrue(Files.notExists(cached.getFirst()));
    }

    @Test
    void pngZopfliKeepsEveryPixel() throws Exception {
        BufferedImage img = new BufferedImage(48, 40, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                img.setRGB(x, y, ((x * 5) << 16) | ((y * 6) << 8) | ((x ^ y) * 3) | (200 << 24));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        byte[] optimized = PngOptimizer.optimize(out.toByteArray());
        byte[] zopfli = PngZopfli.apply(optimized, new ZopfliDeflate(5, null));
        assertTrue(zopfli.length <= optimized.length);
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(zopfli));
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                assertEquals(img.getRGB(x, y), back.getRGB(x, y), x + "," + y);
            }
        }
        byte[] junk = {1, 2, 3};
        assertArrayEquals(junk, PngZopfli.apply(junk, new ZopfliDeflate(5, null)));
    }

    @Test
    void zopfliPackReadsBackWithZipFile(@TempDir Path dir) throws IOException {
        Path src = dir.resolve("src");
        Path model = src.resolve("assets/harbor/models/item/a.json");
        Files.createDirectories(model.getParent());
        Files.write(model, text());
        Path shader = src.resolve("assets/harbor/shaders/include/a.glsl");
        Files.createDirectories(shader.getParent());
        Files.writeString(shader, "// c\nfloat f(float a) {\n    return a * 2.0; // x\n}\n");
        for (ZipConformance level : ZipConformance.values()) {
            PackBuilder.Built built =
                    PackBuilder.build(
                            src,
                            List.of(),
                            dir.resolve(level.key() + ".zip"),
                            new PackBuilder.Meta("97.1", "t"),
                            Map.of(),
                            new PackBuilder.Settings(
                                    new PackOptimizer.Options(
                                            true,
                                            dir.resolve("cache"),
                                            3,
                                            PackOptimizer.Audio.NONE),
                                    Set.of(),
                                    level));
            try (ZipFile zip = new ZipFile(built.zip().toFile())) {
                String glsl =
                        new String(
                                zip.getInputStream(
                                                zip.getEntry(
                                                        "assets/harbor/shaders/include/a.glsl"))
                                        .readAllBytes(),
                                StandardCharsets.UTF_8);
                assertEquals("float f(float a){\nreturn a*2.0;\n}\n", glsl, level.key());
                assertTrue(zip.getEntry("assets/harbor/models/item/a.json") != null);
                assertTrue(zip.getEntry("pack.mcmeta") != null);
            }
            assertEquals(1, built.optimized().shaders());
        }
    }

    // ------------------------------------------------------------------ Ogg

    /** A first Ogg page holding a Vorbis identification header (enough for the header check). */
    private static byte[] vorbisHeader(int channels) {
        ByteBuffer b = ByteBuffer.allocate(96).order(ByteOrder.LITTLE_ENDIAN);
        b.put("OggS".getBytes(StandardCharsets.US_ASCII)).put((byte) 0).put((byte) 2);
        b.putLong(0).putInt(1).putInt(0).putInt(0);
        b.put((byte) 1).put((byte) 30);
        b.put((byte) 1).put("vorbis".getBytes(StandardCharsets.US_ASCII));
        b.putInt(0).put((byte) channels).putInt(44100);
        return b.array();
    }

    @Test
    void vorbisChannelsReadsTheIdentificationHeader() {
        assertEquals(2, OggTranscoder.vorbisChannels(vorbisHeader(2)));
        assertEquals(1, OggTranscoder.vorbisChannels(vorbisHeader(1)));
        assertEquals(0, OggTranscoder.vorbisChannels(new byte[100]));
    }

    @Test
    void missingFfmpegKeepsTheSoundAndSaysSo(@TempDir Path dir) throws IOException {
        byte[] ogg = vorbisHeader(2);
        OggTranscoder t =
                new OggTranscoder(
                        new PackOptimizer.Audio(true, "harbor-no-such-ffmpeg", 2.0, 0.1), dir);
        assertArrayEquals(ogg, t.apply(ogg));
        assertArrayEquals(ogg, t.apply(ogg));
        assertTrue(t.notes().stream().anyMatch(n -> n.contains("ffmpeg")));
        // Disabled: nothing runs, nothing to say
        OggTranscoder off = new OggTranscoder(PackOptimizer.Audio.NONE, dir);
        assertArrayEquals(ogg, off.apply(ogg));
        assertTrue(off.notes().isEmpty());
    }

    @Test
    void musicCapPreservesChannelsAndNeverUpsamples() {
        var settings = new PackOptimizer.Audio(true, "ffmpeg", 2.0, 0.1, 24000, 1.0);
        byte[] header = new byte[64];
        header[26] = 1;
        java.nio.ByteBuffer buffer =
                java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(40, 44100);
        int rate = OggTranscoder.musicRate(header, settings.musicSampleRate());
        assertEquals(24000, rate);
        buffer.putInt(40, 16000);
        assertEquals(16000, OggTranscoder.musicRate(header, settings.musicSampleRate()));
        assertEquals(0, OggTranscoder.musicRate(header, 0));
        Path in = Path.of("in.ogg");
        Path out = Path.of("out.ogg");
        List<String> music = OggTranscoder.command(settings, in, out, rate);
        assertEquals("24000", music.get(music.indexOf("-ar") + 1));
        assertEquals("1.0", music.get(music.indexOf("-q:a") + 1));
        assertTrue(!music.contains("-ac"));
        List<String> effects = OggTranscoder.command(settings, in, out);
        assertTrue(!effects.contains("-ar") && effects.contains("2.0"));
    }

    @Test
    void ffmpegCommandKeepsChannelsAndRate() {
        List<String> cmd =
                OggTranscoder.command(
                        new PackOptimizer.Audio(true, "ffmpeg", 2.0, 0.1),
                        Path.of("in.ogg"),
                        Path.of("out.ogg"));
        assertTrue(cmd.contains("libvorbis"));
        assertTrue(cmd.contains("2.0"));
        assertTrue(!cmd.contains("-ac") && !cmd.contains("-ar"));
    }
}
