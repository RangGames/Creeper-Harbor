package wiki.creeper.harbor.tools.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import wiki.creeper.harbor.boss.logic.DungeonMarker;

/**
 * A room under construction: a box of block states plus DATA markers, written as a vanilla
 * structure file (the format a structure block saves). Every cell is written, water included, so
 * placing the room again resets it completely.
 */
public final class RoomCanvas {

    /** Data version of Minecraft 26.3 (structure files are upgraded from this version). */
    public static final int DATA_VERSION = 5023;

    /** A block state: name plus properties (sorted). */
    public record Block(String name, Map<String, String> props) {

        public Block {
            props = Map.copyOf(new TreeMap<>(props));
        }

        public static Block of(String name, String... kv) {
            Map<String, String> p = new TreeMap<>();
            for (int i = 0; i + 1 < kv.length; i += 2) {
                p.put(kv[i], kv[i + 1]);
            }
            String full = name.contains(":") ? name : "minecraft:" + name;
            if (WATERLOGGABLE.stream().anyMatch(full::endsWith)) {
                p.putIfAbsent("waterlogged", "true");
            }
            return new Block(full, p);
        }
    }

    /** Suffixes of blocks placed waterlogged (the whole dungeon is under water). */
    private static final List<String> WATERLOGGABLE =
            List.of("_slab", "_stairs", "_wall", "iron_bars", "sea_pickle", "glass_pane", "chest");

    public static final Block WATER = Block.of("water", "level", "0");
    public static final Block AIR = Block.of("air");

    /** A cell left out of the structure file: placing the structure keeps the world's block. */
    public static final Block VOID = Block.of("structure_void");

    public final int sx;
    public final int sy;
    public final int sz;
    private final Block[] cells;
    private final Map<Integer, DungeonMarker> markers = new LinkedHashMap<>();

    public RoomCanvas(int sx, int sy, int sz) {
        this(sx, sy, sz, WATER);
    }

    /** A canvas whose untouched cells are {@code fill} ({@link #VOID}: only what is built). */
    public RoomCanvas(int sx, int sy, int sz, Block fill) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.cells = new Block[sx * sy * sz];
        java.util.Arrays.fill(cells, fill);
    }

    private int idx(int x, int y, int z) {
        return (y * sz + z) * sx + x;
    }

    public boolean inside(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz;
    }

    public void set(int x, int y, int z, Block block) {
        if (!inside(x, y, z)) {
            return;
        }
        int i = idx(x, y, z);
        cells[i] = block;
        markers.remove(i);
    }

    public void set(int x, int y, int z, String name, String... props) {
        set(x, y, z, Block.of(name, props));
    }

    public Block get(int x, int y, int z) {
        return inside(x, y, z) ? cells[idx(x, y, z)] : AIR;
    }

    public void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    set(x, y, z, block);
                }
            }
        }
    }

    public void fill(int x1, int y1, int z1, int x2, int y2, int z2, String name, String... props) {
        fill(x1, y1, z1, x2, y2, z2, Block.of(name, props));
    }

    /** Places a DATA marker (structure block) at the cell. */
    public void marker(int x, int y, int z, DungeonMarker marker) {
        if (!inside(x, y, z)) {
            throw new IllegalArgumentException("marker outside the room: " + marker);
        }
        int i = idx(x, y, z);
        cells[i] = Block.of("structure_block", "mode", "data");
        markers.put(i, marker);
    }

    public void marker(int x, int y, int z, DungeonMarker.Kind kind, int index, String arg) {
        marker(x, y, z, new DungeonMarker(kind, index, arg));
    }

    public List<DungeonMarker> markers() {
        return List.copyOf(markers.values());
    }

    /** The structure file (gzip NBT). */
    public byte[] toNbt() throws java.io.IOException {
        Map<Block, Integer> palette = new LinkedHashMap<>();
        List<Object> blocks = new ArrayList<>();
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    int i = idx(x, y, z);
                    Block b = cells[i];
                    if (b.equals(VOID)) {
                        continue;
                    }
                    int state = palette.computeIfAbsent(b, k -> palette.size());
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("pos", List.of(x, y, z));
                    entry.put("state", state);
                    DungeonMarker m = markers.get(i);
                    if (m != null) {
                        Map<String, Object> be = new LinkedHashMap<>();
                        be.put("id", "minecraft:structure_block");
                        be.put("mode", "DATA");
                        be.put("metadata", m.metadata());
                        be.put("name", "");
                        be.put("author", "harbor-tools");
                        entry.put("nbt", be);
                    }
                    blocks.add(entry);
                }
            }
        }
        List<Object> paletteList = new ArrayList<>();
        for (Block b : palette.keySet()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", b.name());
            if (!b.props().isEmpty()) {
                p.put("properties", new LinkedHashMap<String, Object>(new TreeMap<>(b.props())));
            }
            paletteList.add(p);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("DataVersion", DATA_VERSION);
        root.put("size", List.of(sx, sy, sz));
        root.put("palette", paletteList);
        root.put("blocks", blocks);
        root.put("entities", List.of());
        return Nbt.write(root);
    }

    /** Count of cells per block name (tests). */
    public Map<String, Integer> census() {
        Map<String, Integer> out = new HashMap<>();
        for (Block b : cells) {
            out.merge(b.name(), 1, Integer::sum);
        }
        return out;
    }
}
