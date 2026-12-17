package wiki.creeper.harbor.core.inventory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Bounded, compressed RGB preview in player PDC, never attached to the tradeable stack. */
final class ChartPicture {
    static final int SIZE = 128;
    private static final int PIXELS = SIZE * SIZE;

    private ChartPicture() {}

    static byte[] encode(int[] rgb) {
        if (rgb.length != PIXELS) throw new IllegalArgumentException("Invalid chart size");
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            for (int pixel : rgb) out.writeInt(pixel);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    static Optional<int[]> decode(byte[] bytes) {
        if (bytes.length > PIXELS * 5) return Optional.empty();
        try (var in =
                new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(bytes)))) {
            int[] rgb = new int[PIXELS];
            for (int i = 0; i < PIXELS; i++) rgb[i] = in.readInt();
            return in.read() == -1 ? Optional.of(rgb) : Optional.empty();
        } catch (IOException ignored) {
            return Optional.empty();
        }
    }
}
