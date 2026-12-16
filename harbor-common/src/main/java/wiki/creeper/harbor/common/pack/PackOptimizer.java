package wiki.creeper.harbor.common.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Client pack optimizations borrowed from PackSquash (proposed). All lossless except the opt-in
 * sound re-encoding; PNG colour quantization is left out on purpose (every pixel stays unchanged).
 * Non-standard zip tricks are {@link ZipConformance}'s job.
 *
 * <ul>
 *   <li>JSON (.json, .mcmeta, OptiFine .jem/.jpm): comments and whitespace removed; in models the
 *       Blockbench-only keys {@code credit} and {@code groups} are dropped. Kept as is if it does
 *       not parse
 *   <li>Shaders (.fsh, .vsh, .glsl): {@link ShaderMinifier} (comments, indentation, blank lines,
 *       spaces no token needs; the tokens stay the same)
 *   <li>PNG: {@link PngOptimizer} (metadata chunks, colour type/palette/bit depth, filters, max
 *       compression), cached by content hash so rebuilds only work on changed images
 *   <li>Zopfli ({@link Options#zopfli}): PNG image data and the zip entries are deflated with
 *       {@link ZopfliDeflate} (plain deflate, 3-8% smaller, slow; cached)
 *   <li>Ogg Vorbis ({@link Options#audio}, lossy and off unless configured): {@link OggTranscoder}
 *       re-encodes sounds with ffmpeg when that saves enough
 * </ul>
 */
public final class PackOptimizer {

    /** Bump when the optimizer output changes, so old cache entries are not reused. */
    private static final String CACHE_VERSION = "1";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /**
     * @param enabled run the optimizations (false: files are zipped as they are)
     * @param cacheDir where optimized PNGs, Zopfli results and re-encoded sounds are kept between
     *     builds (null: no cache)
     * @param zopfli Zopfli iterations for PNG data and zip entries (0: zlib level 9 only)
     * @param audio Ogg Vorbis re-encoding
     */
    public record Options(boolean enabled, @Nullable Path cacheDir, int zopfli, Audio audio) {
        public static final Options NONE = new Options(false, null);

        public Options(boolean enabled, @Nullable Path cacheDir) {
            this(enabled, cacheDir, 0, Audio.NONE);
        }
    }

    /**
     * Ogg Vorbis re-encoding ({@link OggTranscoder}, lossy, proposed).
     *
     * @param enabled re-encode sounds
     * @param ffmpeg ffmpeg executable (a name on PATH or a path)
     * @param quality Vorbis quality -1 … 10 (2 ≈ 96 kbps stereo / 64 kbps mono)
     * @param musicSampleRate optional music sample rate cap in Hz (zero disables the override)
     * @param musicQuality Vorbis quality when the music cap is enabled
     * @param minSaving smallest size saving (0 … 0.9) for the re-encoded sound to be used
     */
    public record Audio(
            boolean enabled,
            String ffmpeg,
            double quality,
            double minSaving,
            int musicSampleRate,
            double musicQuality) {
        public static final Audio NONE = new Audio(false, "ffmpeg", 2.0, 0.1);

        public Audio(boolean enabled, String ffmpeg, double quality, double minSaving) {
            this(enabled, ffmpeg, quality, minSaving, 0, quality);
        }

        public Audio {
            musicSampleRate = musicSampleRate <= 0 ? 0 : Math.clamp(musicSampleRate, 22050, 48000);
            musicQuality = Math.clamp(musicQuality, -1.0, 10.0);
            quality = Math.clamp(quality, -1.0, 10.0);
            minSaving = Math.clamp(minSaving, 0.0, 0.9);
        }
    }

    /** What the optimizer did in one build. */
    public record Stats(
            int json, int png, int shaders, int sounds, long bytesBefore, long bytesAfter) {
        public long saved() {
            return bytesBefore - bytesAfter;
        }
    }

    private final Options options;
    private final Set<String> usedCacheKeys = new HashSet<>();
    private final @Nullable ZopfliDeflate entryZopfli;
    private final @Nullable ZopfliDeflate pngZopfli;
    private final OggTranscoder ogg;
    private int json;
    private int png;
    private int shaders;
    private int sounds;
    private long before;
    private long after;

    PackOptimizer(Options options) {
        this.options = options;
        boolean zopfli = options.enabled() && options.zopfli() > 0;
        Path cache = options.cacheDir();
        // PNG results are cached whole (png cache), so their Zopfli pass needs no cache of its own
        this.entryZopfli = zopfli ? new ZopfliDeflate(options.zopfli(), cache) : null;
        this.pngZopfli = zopfli ? new ZopfliDeflate(options.zopfli(), null) : null;
        this.ogg = new OggTranscoder(options.enabled() ? options.audio() : Audio.NONE, cache);
    }

    Stats stats() {
        return new Stats(json, png, shaders, sounds, before, after);
    }

    /** Zopfli for the zip entries (null: zlib level 9). */
    @Nullable ZopfliDeflate entryDeflate() {
        return entryZopfli;
    }

    /** Notes for the build log. */
    List<String> notes() {
        return ogg.notes();
    }

    /** Optimized content for a pack path (the input when nothing applies). */
    byte[] apply(String path, byte[] data) throws IOException {
        if (!options.enabled()) {
            return data;
        }
        String ext = extension(path);
        byte[] out =
                switch (ext) {
                    case "json", "mcmeta", "jem", "jpm" -> minifyJson(path, data);
                    case "png" -> optimizePng(data);
                    case "fsh", "vsh", "glsl" -> ShaderMinifier.minify(data);
                    case "ogg" -> ogg.apply(data, path.startsWith("assets/harbor/sounds/music/"));
                    default -> data;
                };
        if (out.length != data.length || !java.util.Arrays.equals(out, data)) {
            if (ext.equals("png")) {
                png++;
            } else if (ext.equals("fsh") || ext.equals("vsh") || ext.equals("glsl")) {
                shaders++;
            } else if (ext.equals("ogg")) {
                sounds++;
            } else {
                json++;
            }
            before += data.length;
            after += out.length;
        }
        return out;
    }

    /** Deletes cached PNGs this build did not use (keeps the cache the size of the pack). */
    void pruneCache() throws IOException {
        ZopfliDeflate z = entryZopfli;
        if (z != null) {
            z.pruneCache();
        }
        ogg.pruneCache();
        Path dir = pngCacheDir();
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                String name = String.valueOf(f.getFileName());
                if (name.endsWith(".png")
                        && !usedCacheKeys.contains(name.substring(0, name.length() - 4))) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    // ------------------------------------------------------------------ JSON

    static byte[] minifyJson(String path, byte[] data) {
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        try {
            JsonElement json = JsonParser.parseString(text);
            if (json.isJsonObject() && isModel(path)) {
                json.getAsJsonObject().remove("credit");
                json.getAsJsonObject().remove("groups");
            }
            byte[] out = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
            return out.length < data.length ? out : data;
        } catch (JsonParseException | IllegalStateException e) {
            return data;
        }
    }

    /** {@code assets/<ns>/models/...json} (Blockbench exports carry credit/groups there). */
    private static boolean isModel(String path) {
        String[] parts = path.split("/", 4);
        return parts.length == 4 && parts[0].equals("assets") && parts[2].equals("models");
    }

    // ------------------------------------------------------------------ PNG

    private byte[] optimizePng(byte[] data) throws IOException {
        Path dir = pngCacheDir();
        if (dir == null) {
            return optimizePngNow(data);
        }
        String key = sha1(data);
        usedCacheKeys.add(key);
        Path cached = dir.resolve(key + ".png");
        if (Files.isRegularFile(cached)) {
            return Files.readAllBytes(cached);
        }
        byte[] out = optimizePngNow(data);
        Files.createDirectories(dir);
        Path tmp = dir.resolve(key + ".tmp");
        Files.write(tmp, out);
        Files.move(tmp, cached, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    private byte[] optimizePngNow(byte[] data) {
        byte[] out = PngOptimizer.optimize(data);
        ZopfliDeflate z = pngZopfli;
        return z == null ? out : PngZopfli.apply(out, z);
    }

    private @Nullable Path pngCacheDir() {
        Path dir = options.cacheDir();
        String zopfli = pngZopfli == null ? "" : "-z" + options.zopfli();
        return dir == null ? null : dir.resolve("png-v" + CACHE_VERSION + zopfli);
    }

    // ------------------------------------------------------------------ Helpers

    static String extension(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot > slash ? path.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
