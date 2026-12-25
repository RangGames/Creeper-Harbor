package wiki.creeper.harbor.npc.dialog.present;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/** Exact advances for the three speech fonts, including fractional pen positions. */
final class DialogueMetrics {
    private static final byte[][] ADVANCES = load();

    private DialogueMetrics() {}

    private static byte[][] load() {
        byte[][] widths = new byte[3][65536];
        for (int i = 0; i < widths.length; i++) {
            Arrays.fill(widths[i], (byte) 48);
            Arrays.fill(widths[i], 0xac00, 0xd7a4, (byte) (48 + 7 * i));
            Arrays.fill(widths[i], 0xeba0, 0xeba3, (byte) 64);
        }
        var stream =
                Objects.requireNonNull(
                        DialogueMetrics.class.getResourceAsStream("/dialogue-advances.txt"));
        try (var reader =
                new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.startsWith("#") || line.isBlank()) continue;
                String[] fields = line.split(" ", -1);
                int cp = Integer.parseInt(fields[0], 16);
                for (int i = 0; i < widths.length; i++)
                    widths[i][cp] = (byte) Integer.parseInt(fields[i + 1]);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return widths;
    }

    static int eighths(int cp, int size) {
        return cp > 0xffff ? 48 : Byte.toUnsignedInt(ADVANCES[size - 7][cp]);
    }
}
