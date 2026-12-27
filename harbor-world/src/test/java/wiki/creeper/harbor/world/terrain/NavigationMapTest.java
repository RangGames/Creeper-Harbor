package wiki.creeper.harbor.world.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;

class NavigationMapTest {
    @Test
    void deploymentPlanIsPinnedUniqueAndBounded() throws Exception {
        byte[] bytes;
        try (var source =
                Objects.requireNonNull(
                        getClass().getResourceAsStream("/navigation/harbor-main.nav.gz"))) {
            bytes = source.readAllBytes();
        }
        assertEquals(
                NavigationMap.DIGEST,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        try (var in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
            assertEquals(0x4e415631, in.readInt());
            int colors = in.readInt();
            assertEquals(6171, in.readInt());
            assertEquals(125832, in.readInt());
            var names = new HashSet<String>();
            for (int i = 0; i < colors; i++) assertTrue(names.add(in.readUTF()));
            var chunks = new HashSet<Integer>();
            int touched = 0;
            int changes = 0;
            for (int i = 0; i < 6171; i++) {
                int cx = in.readShort(), cz = in.readShort(), count = in.readUnsignedShort();
                assertTrue(chunks.add((cx << 16) | (cz & 65535)));
                if (count > 0) touched++;
                var seen = new HashSet<Integer>();
                for (int j = 0; j < count; j++) {
                    int pos = in.readUnsignedByte(), y = in.readByte();
                    int x = cx * 16 + (pos >> 4), z = cz * 16 + (pos & 15);
                    assertTrue(seen.add(y * 256 + pos));
                    assertTrue(
                            x >= -3360
                                    && x <= 3200
                                    && y >= -28
                                    && y <= 38
                                    && z >= -3100
                                    && z <= 2600);
                    int from = in.readUnsignedByte(), to = in.readUnsignedByte();
                    assertTrue(from < colors && to < colors);
                    assertNotEquals(from, to);
                    changes++;
                }
            }
            assertEquals(463, touched);
            assertEquals(125832, changes);
            assertEquals(-1, in.read());
        }
    }
}
