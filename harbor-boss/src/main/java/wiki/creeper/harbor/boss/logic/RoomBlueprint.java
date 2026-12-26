package wiki.creeper.harbor.boss.logic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * Expand the generated room once on a worker. Only the small set of distinct block states needs
 * Bukkit's main thread. Sparse, hand-built and tile-bearing structures keep the vanilla path.
 */
public record RoomBlueprint(
        int width,
        int height,
        int depth,
        List<String> palette,
        List<Integer> states,
        Map<Integer, DungeonMarker> markers) {
    public static Optional<RoomBlueprint> decode(byte[] bytes) throws IOException {
        Map<String, Object> root;
        try {
            root = StructureNbt.read(new ByteArrayInputStream(bytes));
        } catch (StructureNbt.NativeTags ignored) {
            return Optional.empty();
        }
        if (!(root.get("blocks") instanceof List<?> cells)
                || !(root.get("palette") instanceof List<?> types)
                || !(root.get("size") instanceof List<?> size)
                || size.size() != 3
                || !(root.get("entities") instanceof List<?> entities)
                || !entities.isEmpty()) return Optional.empty();
        int sx = value(size.get(0), 1, 256),
                sy = value(size.get(1), 1, 256),
                sz = value(size.get(2), 1, 200);
        int volume = sx * sy * sz;
        if (volume > 800000 || types.isEmpty() || types.size() > 4096)
            throw new IOException("Invalid room size");
        if (cells.size() != volume) return Optional.empty();
        var states = new Integer[volume];
        Arrays.fill(states, -1);
        var palette = new ArrayList<String>();
        for (Object entry : types) {
            if (!(entry instanceof Map<?, ?> type) || !(type.get("id") instanceof String id))
                return Optional.empty();
            if (type.get("properties") instanceof Map<?, ?> props && !props.isEmpty()) {
                var joined = new StringJoiner(",", "[", "]");
                props.forEach((k, v) -> joined.add(k + "=" + v));
                palette.add(id + joined);
            } else palette.add(id);
        }
        var markers = new LinkedHashMap<Integer, DungeonMarker>();
        for (Object entry : cells) {
            if (!(entry instanceof Map<?, ?> cell)
                    || !(cell.get("pos") instanceof List<?> pos)
                    || pos.size() != 3) throw new IOException("Missing position");
            int x = value(pos.get(0), 0, sx - 1),
                    y = value(pos.get(1), 0, sy - 1),
                    z = value(pos.get(2), 0, sz - 1);
            int index = (y * sz + z) * sx + x;
            if (states[index] != -1) throw new IOException("Duplicate room position");
            int state = value(cell.get("state"), 0, types.size() - 1);
            states[index] = state;
            if (cell.get("nbt") instanceof Map<?, ?> nbt) {
                if (!"harbor-tools".equals(nbt.get("author"))
                        || !"DATA".equals(nbt.get("mode"))
                        || !(nbt.get("metadata") instanceof String meta)
                        || !palette.get(state).equals("minecraft:structure_block[mode=data]"))
                    return Optional.empty();
                markers.put(
                        index,
                        DungeonMarker.parse(meta)
                                .orElseThrow(() -> new IOException("Invalid room marker")));
            } else if (palette.get(state).startsWith("minecraft:structure_block"))
                throw new IOException("Missing room metadata");
        }
        if (markers.isEmpty()) return Optional.empty();
        return Optional.of(
                new RoomBlueprint(
                        sx, sy, sz, List.copyOf(palette), List.of(states), Map.copyOf(markers)));
    }

    private static int value(@org.jspecify.annotations.Nullable Object input, int min, int max)
            throws IOException {
        if (input instanceof Integer i && i >= min && i <= max) return i;
        throw new IOException("Invalid structure coordinate or palette index");
    }
}
