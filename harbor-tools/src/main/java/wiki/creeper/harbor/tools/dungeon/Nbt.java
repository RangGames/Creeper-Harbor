package wiki.creeper.harbor.tools.dungeon;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Minimal NBT for structure files: compound, list, int and string tags, gzip compressed with a zero
 * header time so the same input always gives the same bytes. Values are plain Java objects: {@code
 * Map<String, Object>} (compound, insertion order kept), {@code List<?>} (list), {@link Integer}
 * (int) and {@link String} (string).
 */
public final class Nbt {

    private static final byte END = 0;
    private static final byte INT = 3;
    private static final byte STRING = 8;
    private static final byte LIST = 9;
    private static final byte COMPOUND = 10;

    private Nbt() {}

    /** Gzip compressed root compound with an empty name. */
    public static byte[] write(Map<String, Object> root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(COMPOUND);
            out.writeUTF("");
            compound(out, root);
        }
        return bytes.toByteArray();
    }

    /** Reads a gzip compressed root compound (tests and checks). */
    public static Map<String, Object> read(InputStream raw) throws IOException {
        return wiki.creeper.harbor.boss.logic.StructureNbt.read(raw);
    }

    private static byte type(Object value) {
        return switch (value) {
            case Integer _ -> INT;
            case String _ -> STRING;
            case List<?> _ -> LIST;
            case Map<?, ?> _ -> COMPOUND;
            default -> throw new IllegalArgumentException("unsupported NBT value " + value);
        };
    }

    private static void compound(DataOutputStream out, Map<String, Object> map) throws IOException {
        for (Map.Entry<String, Object> e : map.entrySet()) {
            out.writeByte(type(e.getValue()));
            out.writeUTF(e.getKey());
            payload(out, e.getValue());
        }
        out.writeByte(END);
    }

    @SuppressWarnings("unchecked")
    private static void payload(DataOutputStream out, Object value) throws IOException {
        switch (value) {
            case Integer i -> out.writeInt(i);
            case String s -> out.writeUTF(s);
            case List<?> list -> {
                byte t = list.isEmpty() ? END : type(list.getFirst());
                out.writeByte(t);
                out.writeInt(list.size());
                for (Object o : list) {
                    payload(out, o);
                }
            }
            case Map<?, ?> map -> compound(out, (Map<String, Object>) map);
            default -> throw new IllegalArgumentException("unsupported NBT value " + value);
        }
    }
}
