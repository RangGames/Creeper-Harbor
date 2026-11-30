package wiki.creeper.harbor.common.pack;

import com.googlecode.pngtastic.core.processing.zopfli.Options;
import com.googlecode.pngtastic.core.processing.zopfli.Zopfli;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import org.jspecify.annotations.Nullable;

/**
 * Zopfli compression for the client pack (proposed): a slower search that writes ordinary deflate
 * streams 3-8% smaller than zlib level 9, so every client and tool still reads them. Uses the Java
 * port of Google's Zopfli in pngtastic (com.github.depsypher:pngtastic, Apache-2.0 code, MIT
 * package; Core's PluginLoader downloads it with the other server-runtime libraries).
 *
 * <p>Zopfli takes about a second per megabyte, so results are cached by content hash: a rebuild
 * only compresses changed files. The output never grows past zlib level 9 (the smaller is kept).
 * Not thread safe (Zopfli keeps its working buffers): one instance per build.
 */
final class ZopfliDeflate {

    /** Bump when the output changes, so old cache entries are not reused. */
    private static final String CACHE_VERSION = "1";

    /** Larger inputs take too long; they use zlib level 9 (proposed). */
    static final int MAX_INPUT = 8 << 20;

    /**
     * Zopfli master block (the input is split into these before block splitting). Zopfli allocates
     * about 48 bytes per byte of it once per instance: 512 KiB → about 24 MiB.
     */
    private static final int MASTER_BLOCK = 1 << 19;

    private final int iterations;
    private final @Nullable Path cacheDir;
    private final Set<String> usedKeys = new HashSet<>();
    private @Nullable Zopfli zopfli;

    /**
     * @param iterations Zopfli iterations (15 is Zopfli's default; more is slower and rarely
     *     smaller)
     * @param cacheRoot where compressed results are kept between builds (null: no cache)
     */
    ZopfliDeflate(int iterations, @Nullable Path cacheRoot) {
        this.iterations = Math.clamp(iterations, 1, 100);
        this.cacheDir =
                cacheRoot == null
                        ? null
                        : cacheRoot.resolve("zopfli-v" + CACHE_VERSION + "-i" + this.iterations);
    }

    /** Raw deflate stream (zip entries). */
    byte[] raw(byte[] data) throws IOException {
        return compress(data, false);
    }

    /** Zlib stream (PNG IDAT). */
    byte[] zlib(byte[] data) throws IOException {
        return compress(data, true);
    }

    private byte[] compress(byte[] data, boolean zlibFormat) throws IOException {
        byte[] level9 = deflate9(data, zlibFormat);
        if (data.length > MAX_INPUT || data.length < 64) {
            return level9;
        }
        Path cached = null;
        Path dir = cacheDir;
        if (dir != null) {
            String key = sha1(data) + (zlibFormat ? "z" : "r");
            usedKeys.add(key);
            cached = dir.resolve(key + ".bin");
            if (Files.isRegularFile(cached)) {
                byte[] hit = Files.readAllBytes(cached);
                return hit.length < level9.length ? hit : level9;
            }
        }
        Zopfli z = zopfli;
        if (z == null) {
            z = new Zopfli(MASTER_BLOCK);
            zopfli = z;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(level9.length + 64);
        z.compress(
                new Options(
                        zlibFormat ? Options.OutputFormat.ZLIB : Options.OutputFormat.DEFLATE,
                        Options.BlockSplitting.FIRST,
                        iterations),
                data,
                out);
        byte[] result = out.toByteArray();
        if (cached != null && dir != null) {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(cached.getFileName() + ".tmp");
            Files.write(tmp, result);
            Files.move(tmp, cached, StandardCopyOption.REPLACE_EXISTING);
        }
        return result.length < level9.length ? result : level9;
    }

    /** Deletes cached results this build did not use. */
    void pruneCache() throws IOException {
        Path dir = cacheDir;
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                String name = String.valueOf(f.getFileName());
                if (name.endsWith(".bin")
                        && !usedKeys.contains(name.substring(0, name.length() - 4))) {
                    Files.deleteIfExists(f);
                }
            }
        }
    }

    /** zlib level 9 in the same framing (the fallback and the size to beat). */
    static byte[] deflate9(byte[] data, boolean zlibFormat) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, !zlibFormat);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length / 2));
            byte[] buf = new byte[64 * 1024];
            while (!deflater.finished()) {
                int n = deflater.deflate(buf);
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
