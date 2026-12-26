package wiki.creeper.harbor.boss.logic;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Bounded reader shared with harbor-tools for its generated room format. No Bukkit state is touched
 * here. Structures containing native block entities use the server's normal decoder.
 */
public final class StructureNbt {
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int END = 0, INT = 3, STRING = 8, LIST = 9, COMPOUND = 10;

    private StructureNbt() {}

    public static Map<String, Object> read(InputStream raw) throws IOException {
        try (var gzip = new GZIPInputStream(raw)) {
            byte[] bytes = gzip.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES)
                throw new IOException("Room exceeds uncompressed size limit");
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (in.readByte() != COMPOUND) throw new IOException("Missing structure compound");
                in.readUTF();
                Map<String, Object> root = compound(in, 0);
                if (in.read() != -1) throw new IOException("Trailing structure data");
                return root;
            }
        }
    }

    /** Vanilla editors may use a wider set of tag types than the generator. */
    public static final class NativeTags extends IOException {
        NativeTags() {
            super("Use native structure decoder");
        }
    }

    private static Map<String, Object> compound(DataInputStream in, int depth) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        while (true) {
            int t = in.readUnsignedByte();
            if (t == END) return map;
            String name = in.readUTF();
            if (map.size() >= 256 || map.put(name, payload(in, t, depth + 1)) != null)
                throw new IOException("Invalid structure compound");
        }
    }

    private static Object payload(DataInputStream in, int tag, int depth) throws IOException {
        if (depth > 16) throw new IOException("Structure too deeply nested");
        return switch (tag) {
            case INT -> in.readInt();
            case STRING -> in.readUTF();
            case LIST -> {
                int et = in.readUnsignedByte();
                int n = in.readInt();
                if (n < 0 || n > 800000 || n > in.available())
                    throw new IOException("Invalid structure list");
                List<Object> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) list.add(payload(in, et, depth + 1));
                yield list;
            }
            case COMPOUND -> compound(in, depth);
            default -> throw new NativeTags();
        };
    }
}
