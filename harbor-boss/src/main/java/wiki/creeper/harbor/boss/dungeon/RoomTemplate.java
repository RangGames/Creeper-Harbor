package wiki.creeper.harbor.boss.dungeon;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.BlockVector;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.logic.DungeonMarker;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.RoomBlueprint;

/** A decoded palette, indexed bottom-up. No structure blocks need to be placed in the world. */
final class RoomTemplate {
    private final BlockVector size;
    private final BlockData[] data;
    private final Map<Integer, TileState> tiles = new HashMap<>();
    private final Map<Integer, DungeonMarker> markers = new LinkedHashMap<>();

    interface Prepared {
        RoomTemplate materialize() throws IOException;
    }

    static Prepared read(byte[] bytes) throws IOException {
        var data = RoomBlueprint.decode(bytes);
        return data.isPresent() ? () -> new RoomTemplate(data.orElseThrow()) : () -> decode(bytes);
    }

    private RoomTemplate(RoomBlueprint room) throws IOException {
        size = new BlockVector(room.width(), room.height(), room.depth());
        BlockData[] palette =
                room.palette().stream().map(Bukkit::createBlockData).toArray(BlockData[]::new);
        data = new BlockData[room.states().size()];
        for (int i = 0; i < data.length; i++) data[i] = palette[room.states().get(i)];
        markers.putAll(room.markers());
        checkMarkers();
    }

    private static RoomTemplate decode(byte[] bytes) throws IOException {
        var s = Bukkit.getStructureManager().loadStructure(new ByteArrayInputStream(bytes));
        if (s.getPalettes().isEmpty()) throw new IOException("Missing room palette");
        return new RoomTemplate(s.getSize(), s.getPalettes().getFirst().getBlocks());
    }

    private RoomTemplate(BlockVector size, List<BlockState> palette) throws IOException {
        this.size = size;
        int sx = size.getBlockX(), sy = size.getBlockY(), sz = size.getBlockZ();
        if (sx < 1
                || sy < 1
                || sz < 1
                || sx > 256
                || sy > 256
                || sz > 200
                || (long) sx * sy * sz > 800000) throw new IOException("Invalid room size " + size);
        data = new BlockData[sx * sy * sz];
        BlockData air = Material.AIR.createBlockData();
        java.util.Arrays.fill(data, air);
        for (BlockState state : palette) {
            int x = state.getX(), y = state.getY(), z = state.getZ();
            if (x < 0 || x >= sx || y < 0 || y >= sy || z < 0 || z >= sz)
                throw new IOException("Position outside room");
            int index = (y * sz + z) * sx + x;
            data[index] = state.getBlockData();
            if (state instanceof org.bukkit.block.Structure marker) {
                var parsed =
                        DungeonMarker.parse(marker.getMetadata())
                                .orElseThrow(() -> new IOException("Invalid marker at " + index));
                markers.put(index, parsed);
            } else if (state instanceof TileState tile) tiles.put(index, tile);
        }
        checkMarkers();
    }

    private void checkMarkers() throws IOException {
        if (count(Kind.SPAWN) != 1 || count(Kind.AIR) < 1)
            throw new IOException("Missing spawn or air pocket");
    }

    int count(Kind kind) {
        return (int) markers.values().stream().filter(m -> m.kind() == kind).count();
    }

    void validate(DungeonDef.Room room) {
        boolean valid =
                switch (room.objective()) {
                    case EXPLORE -> count(Kind.GOAL) > 0;
                    case GLYPHS -> indexed(Kind.GLYPH);
                    case RINGS -> indexed(Kind.RING);
                    case GUARDIANS -> count(Kind.MOB) > 0;
                    case TREASURE -> count(Kind.CHEST) > 0;
                    case ELITE -> count(Kind.ELITE) == 1 && count(Kind.CHEST) > 0;
                    case BOSS -> count(Kind.ARENA) == 1 && room.boss() != null;
                };
        if (!valid)
            throw new IllegalArgumentException("Missing objective markers in " + room.structure());
    }

    private boolean indexed(Kind kind) {
        int n = count(kind);
        return n > 0
                && markers.values().stream()
                                .filter(m -> m.kind() == kind)
                                .map(DungeonMarker::index)
                                .distinct()
                                .count()
                        == n;
    }

    BlockVector size() {
        return size;
    }

    int volume() {
        return data.length;
    }

    int x(int i) {
        return i % size.getBlockX();
    }

    int y(int i) {
        return i / (size.getBlockX() * size.getBlockZ());
    }

    int z(int i) {
        return i / size.getBlockX() % size.getBlockZ();
    }

    Map<Integer, DungeonMarker> markers() {
        return markers;
    }

    /** Preserve the water level of each hall and the dry deck where the arena marker was. */
    private BlockData markerData(int i, DungeonMarker marker, DungeonBalance balance) {
        return switch (marker.kind()) {
            case ARENA -> Material.SPRUCE_PLANKS.createBlockData();
            case GLYPH ->
                    DungeonWorld.material(balance.glyphIdleBlock(), Material.CHISELED_STONE_BRICKS)
                            .createBlockData();
            case GATE -> {
                BlockData gate =
                        DungeonWorld.material(balance.gateBlock(), Material.IRON_BARS)
                                .createBlockData();
                if (gate instanceof Waterlogged w) w.setWaterlogged(true);
                if (gate instanceof org.bukkit.block.data.MultipleFacing bars) {
                    for (var face :
                            List.of(
                                    org.bukkit.block.BlockFace.NORTH,
                                    org.bukkit.block.BlockFace.SOUTH))
                        if (bars.getAllowedFaces().contains(face)) bars.setFace(face, true);
                }
                yield gate;
            }
            default -> {
                int step = size.getBlockX() * size.getBlockZ();
                int above = i + step;
                while (above < data.length && markers.containsKey(above)) above += step;
                boolean dry = above >= data.length || data[above].getMaterial().isAir();
                yield (dry ? Material.AIR : Material.WATER).createBlockData();
            }
        };
    }

    void write(Block b, int index, DungeonBalance balance) {
        DungeonMarker marker = markers.get(index);
        BlockData target = marker == null ? data[index] : markerData(index, marker, balance);
        TileState tile = tiles.get(index);
        if (tile != null) {
            if (!tile.copy(b.getLocation()).update(true, false))
                throw new IllegalStateException("Tile could not be placed");
        } else if (b.getType() != target.getMaterial() || !b.getBlockData().equals(target)) {
            b.setBlockData(target, false);
        }
    }
}
