package wiki.creeper.harbor.common.pack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import org.jspecify.annotations.Nullable;

/**
 * Re-compresses a PNG's image data with Zopfli (after {@link PngOptimizer} picked the colour type
 * and filters, proposed). The pixels, the filters and every other chunk stay as they are; only the
 * zlib stream of the IDAT chunks gets smaller. Anything unusual (APNG, IDAT chunks that are not
 * consecutive, a broken stream) is returned unchanged.
 */
final class PngZopfli {

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    /** Decompressed image data limit (the optimizer re-encodes up to 4096×4096 RGBA). */
    private static final int MAX_RAW = 4096 * (4096 * 4 + 1);

    private PngZopfli() {}

    /** The PNG with Zopfli image data when that is smaller, else the input. */
    static byte[] apply(byte[] png, ZopfliDeflate zopfli) {
        try {
            byte[] out = recompress(png, zopfli);
            return out != null && out.length < png.length ? out : png;
        } catch (IOException | DataFormatException | RuntimeException e) {
            return png;
        }
    }

    private static byte @Nullable [] recompress(byte[] png, ZopfliDeflate zopfli)
            throws IOException, DataFormatException {
        if (png.length < 8 || !Arrays.equals(Arrays.copyOf(png, 8), SIGNATURE)) {
            return null;
        }
        ByteBuffer b = ByteBuffer.wrap(png);
        b.position(8);
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        ByteArrayOutputStream before = new ByteArrayOutputStream();
        ByteArrayOutputStream after = new ByteArrayOutputStream();
        int state = 0; // 0 before IDAT, 1 in IDAT run, 2 after
        while (b.remaining() >= 12) {
            int start = b.position();
            int len = b.getInt();
            if (len < 0 || len > b.remaining() - 8) {
                return null;
            }
            byte[] type = new byte[4];
            b.get(type);
            String name = new String(type, StandardCharsets.ISO_8859_1);
            if (name.equals("acTL") || name.equals("fdAT")) {
                return null;
            }
            byte[] data = new byte[len];
            b.get(data);
            b.getInt();
            int end = b.position();
            if (name.equals("IDAT")) {
                if (state == 2) {
                    return null;
                }
                state = 1;
                idat.writeBytes(data);
            } else {
                if (state == 1) {
                    state = 2;
                }
                (state == 0 ? before : after).write(png, start, end - start);
            }
        }
        if (state == 0) {
            return null;
        }
        byte[] raw = inflate(idat.toByteArray());
        if (raw == null) {
            return null;
        }
        byte[] packed = zopfli.zlib(raw);
        if (packed.length >= idat.size()) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(png.length);
        out.writeBytes(SIGNATURE);
        before.writeTo(out);
        byte[] type = "IDAT".getBytes(StandardCharsets.ISO_8859_1);
        out.writeBytes(ByteBuffer.allocate(4).putInt(packed.length).array());
        out.writeBytes(type);
        out.writeBytes(packed);
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(packed);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
        after.writeTo(out);
        return out.toByteArray();
    }

    private static byte @Nullable [] inflate(byte[] data) throws DataFormatException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 4);
            byte[] buf = new byte[64 * 1024];
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    return null;
                }
                out.write(buf, 0, n);
                if (out.size() > MAX_RAW) {
                    return null;
                }
            }
            return out.toByteArray();
        } finally {
            inflater.end();
        }
    }
}
