package wiki.creeper.harbor.common.pack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Lossy Ogg Vorbis re-encoding for the client pack (PackSquash's audio step, proposed). Runs an
 * external ffmpeg (with libvorbis) because there is no Java Vorbis encoder.
 *
 * <ul>
 *   <li>Preserve channels and sample rate unless a music-specific rate cap is configured. Stereo
 *       music stays stereo and positional sounds stay mono.
 *   <li>The result is used only when it saves at least {@link PackOptimizer.Audio#minSaving}:
 *       sounds already at or below that quality's bitrate are left alone, so nothing is re-encoded
 *       twice for little gain
 *   <li>Results are cached by content hash and settings; ffmpeg runs in bit exact mode
 *   <li>Without ffmpeg (or when it fails) the sound goes in unchanged and a note says why
 * </ul>
 */
final class OggTranscoder {

    /** Bump when the output changes, so old cache entries are not reused. */
    private static final String CACHE_VERSION = "1";

    /** One sound may take this long to encode. */
    private static final long TIMEOUT_SECONDS = 120;

    private final PackOptimizer.Audio options;
    private final @Nullable Path cacheDir;
    private final Path workDir;
    private final Set<String> usedKeys = new HashSet<>();
    private final List<String> failures = new ArrayList<>();
    private boolean missing;

    /**
     * @param cacheRoot where re-encoded sounds are kept between builds (null: a temp folder, no
     *     cache)
     */
    OggTranscoder(PackOptimizer.Audio options, @Nullable Path cacheRoot) {
        this.options = options;
        String tag = String.format(Locale.ROOT, "ogg-v%s-q%.1f", CACHE_VERSION, options.quality());
        this.cacheDir = cacheRoot == null ? null : cacheRoot.resolve(tag);
        this.workDir =
                cacheRoot == null
                        ? Path.of(System.getProperty("java.io.tmpdir"), "harbor-ogg")
                        : cacheRoot.resolve("ogg-work");
    }

    /** Smaller sound, or the input (disabled, no ffmpeg, not Vorbis, too little saving). */
    byte[] apply(byte[] ogg) throws IOException {
        return apply(ogg, false);
    }

    byte[] apply(byte[] ogg, boolean music) throws IOException {
        if (!options.enabled() || missing || vorbisChannels(ogg) == 0) {
            return ogg;
        }
        int rate = music ? musicRate(ogg, options.musicSampleRate()) : 0;
        String key = sha1(ogg) + (rate > 0 ? "-m" + rate + "q" + options.musicQuality() : "");
        usedKeys.add(key);
        Path dir = cacheDir;
        Path cached = dir == null ? null : dir.resolve(key + ".ogg");
        byte[] out;
        if (cached != null && Files.isRegularFile(cached)) {
            out = Files.readAllBytes(cached);
        } else {
            byte[] encoded = encode(ogg, key, rate);
            if (encoded == null) {
                return ogg;
            }
            out = encoded;
            if (cached != null && dir != null) {
                Files.createDirectories(dir);
                Path tmp = dir.resolve(key + ".tmp");
                Files.write(tmp, out);
                Files.move(tmp, cached, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        boolean worth = out.length > 0 && out.length <= ogg.length * (1.0 - options.minSaving());
        return worth ? out : ogg;
    }

    /** Notes for the build log (missing ffmpeg, failed sounds). */
    List<String> notes() {
        List<String> notes = new ArrayList<>();
        if (missing) {
            notes.add(
                    "소리 재압축: ffmpeg를 찾지 못해 건너뛰었습니다"
                            + " (pack.audio.ffmpeg에 경로를 적거나 PATH에 ffmpeg를 둡니다)");
        }
        if (!failures.isEmpty()) {
            notes.add(
                    "소리 재압축 실패 "
                            + failures.size()
                            + "개 (원본 사용): "
                            + String.join(", ", failures.subList(0, Math.min(5, failures.size())))
                            + (failures.size() > 5 ? ", …" : ""));
        }
        return notes;
    }

    /** Deletes cached sounds this build did not use. */
    void pruneCache() throws IOException {
        Path dir = cacheDir;
        if (!options.enabled() || dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                String name = String.valueOf(f.getFileName());
                if (name.endsWith(".ogg")
                        && !usedKeys.contains(name.substring(0, name.length() - 4))) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    private byte @Nullable [] encode(byte[] ogg, String key, int rate) throws IOException {
        Files.createDirectories(workDir);
        Path in = workDir.resolve(key + "-in.ogg");
        Path out = workDir.resolve(key + "-out.ogg");
        Files.write(in, ogg);
        try {
            Process process;
            try {
                process =
                        new ProcessBuilder(command(options, in, out, rate))
                                .redirectErrorStream(true)
                                .redirectOutput(workDir.resolve(key + ".log").toFile())
                                .start();
            } catch (IOException e) {
                // Not installed or not runnable: skip the rest of the build's sounds too
                missing = true;
                return null;
            }
            boolean done;
            try {
                done = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("소리 재압축이 중단되었습니다", e);
            }
            if (!done) {
                process.destroyForcibly();
            }
            if (!done || process.exitValue() != 0 || !Files.isRegularFile(out)) {
                failures.add(key.substring(0, 8));
                return null;
            }
            return Files.readAllBytes(out);
        } finally {
            Files.deleteIfExists(in);
            Files.deleteIfExists(out);
            Files.deleteIfExists(workDir.resolve(key + ".log"));
        }
    }

    /** ffmpeg arguments: Vorbis at the quality, same channels and rate, no metadata, bit exact. */
    static List<String> command(PackOptimizer.Audio options, Path in, Path out) {
        return command(options, in, out, 0);
    }

    static int musicRate(byte[] ogg, int limit) {
        if (limit <= 0 || ogg.length < 27) {
            return 0;
        }
        int at = 27 + (ogg[26] & 0xff) + 12;
        if (at + 4 > ogg.length) {
            return 0;
        }
        int source = ByteBuffer.wrap(ogg).order(ByteOrder.LITTLE_ENDIAN).getInt(at);
        return source > 0 ? Math.min(source, limit) : 0;
    }

    static List<String> command(PackOptimizer.Audio options, Path in, Path out, int rate) {
        List<String> args =
                new ArrayList<>(
                        List.of(
                                options.ffmpeg(),
                                "-hide_banner",
                                "-nostdin",
                                "-loglevel",
                                "error",
                                "-y",
                                "-i",
                                in.toString(),
                                "-map",
                                "0:a:0",
                                "-map_metadata",
                                "-1",
                                "-c:a",
                                "libvorbis",
                                "-q:a",
                                String.format(
                                        Locale.ROOT,
                                        "%.1f",
                                        rate > 0 ? options.musicQuality() : options.quality()),
                                "-fflags",
                                "+bitexact",
                                "-flags:a",
                                "+bitexact",
                                out.toString()));
        if (rate > 0) {
            args.addAll(args.size() - 1, List.of("-ar", Integer.toString(rate)));
        }
        return args;
    }

    /** Channels from the Vorbis identification header (0 when the data is not Ogg Vorbis). */
    static int vorbisChannels(byte[] ogg) {
        if (ogg.length < 64 || ogg[0] != 'O' || ogg[1] != 'g' || ogg[2] != 'g' || ogg[3] != 'S') {
            return 0;
        }
        int segments = ogg[26] & 0xff;
        int at = 27 + segments;
        if (at + 12 > ogg.length) {
            return 0;
        }
        ByteBuffer b = ByteBuffer.wrap(ogg, at, 12).order(ByteOrder.LITTLE_ENDIAN);
        byte type = b.get();
        byte[] magic = new byte[6];
        b.get(magic);
        if (type != 1 || !new String(magic, StandardCharsets.US_ASCII).equals("vorbis")) {
            return 0;
        }
        b.getInt();
        return b.get() & 0xff;
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
