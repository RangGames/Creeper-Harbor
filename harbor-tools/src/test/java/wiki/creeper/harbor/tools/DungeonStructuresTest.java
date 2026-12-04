package wiki.creeper.harbor.tools;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.DungeonMarker;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.tools.dungeon.DungeonStructures;
import wiki.creeper.harbor.tools.dungeon.Nbt;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas;

/**
 * The committed dungeon structures are what the generator makes (run ./gradlew dungeonStructures
 * after changing a room), and every room has the markers its objective needs.
 */
class DungeonStructuresTest {

    private static final Path CONTENT = Path.of("../content");

    @Test
    void committedFilesAreUpToDate() throws IOException {
        for (var dungeon : DungeonStructures.all().entrySet()) {
            for (var room : dungeon.getValue().entrySet()) {
                Path file =
                        CONTENT.resolve("structures")
                                .resolve(
                                        DungeonStructures.path(dungeon.getKey(), room.getKey())
                                                + ".nbt");
                assertTrue(Files.isRegularFile(file), "missing " + file);
                assertArrayEquals(
                        room.getValue().toNbt(),
                        Files.readAllBytes(file),
                        file + " is stale: run ./gradlew dungeonStructures");
            }
        }
    }

    @Test
    void outputIsDeterministic() throws IOException {
        var a = DungeonStructures.all().get("sunken_palace");
        var b = DungeonStructures.all().get("sunken_palace");
        for (String room : a.keySet()) {
            assertArrayEquals(a.get(room).toNbt(), b.get(room).toNbt(), room);
        }
    }

    @Test
    void structureFileShape() throws IOException {
        RoomCanvas gate = DungeonStructures.all().get("sunken_palace").get("gate_hall");
        Map<String, Object> root = Nbt.read(new ByteArrayInputStream(gate.toNbt()));
        assertEquals(RoomCanvas.DATA_VERSION, root.get("DataVersion"));
        assertEquals(List.of(gate.sx, gate.sy, gate.sz), root.get("size"));
        assertEquals(gate.sx * gate.sy * gate.sz, ((List<?>) root.get("blocks")).size());
        int markers = 0;
        for (Object o : (List<?>) root.get("blocks")) {
            Map<?, ?> block = (Map<?, ?>) o;
            if (block.get("nbt") instanceof Map<?, ?> nbt) {
                markers++;
                assertEquals("DATA", nbt.get("mode"));
                assertTrue(DungeonMarker.parse((String) nbt.get("metadata")).isPresent());
            }
        }
        assertEquals(gate.markers().size(), markers);
    }

    @Test
    void roomsHaveTheirMarkers() {
        Map<String, RoomCanvas> rooms = DungeonStructures.all().get("sunken_palace");
        List<String> names = new ArrayList<>(rooms.keySet());
        for (int i = 0; i < names.size(); i++) {
            RoomCanvas room = rooms.get(names.get(i));
            List<Kind> kinds = room.markers().stream().map(DungeonMarker::kind).toList();
            assertEquals(1, kinds.stream().filter(k -> k == Kind.SPAWN).count(), names.get(i));
            assertTrue(kinds.contains(Kind.AIR), names.get(i) + " needs an air pocket");
            // Finales have no exit; every other room a 3 wide x 4 tall exit gate
            boolean last = Set.of("throne_room", "throne_hall").contains(names.get(i));
            assertEquals(
                    last ? 0 : 12,
                    kinds.stream().filter(k -> k == Kind.GATE).count(),
                    names.get(i));
            // odd depth so the centered doorways line up between rooms
            assertEquals(1, room.sz % 2, names.get(i));
        }
        assertTrue(kinds(rooms, "gate_hall").contains(Kind.GOAL));
        assertEquals(4, kinds(rooms, "glyph_hall").stream().filter(k -> k == Kind.GLYPH).count());
        assertEquals(5, kinds(rooms, "current_hall").stream().filter(k -> k == Kind.RING).count());
        assertTrue(kinds(rooms, "guardian_court").contains(Kind.MOB));
        assertTrue(kinds(rooms, "throne_room").contains(Kind.ELITE));
        assertTrue(kinds(rooms, "throne_room").contains(Kind.CHEST));
        // Random layout extras: one more room per group and the two branch rooms
        assertTrue(kinds(rooms, "flooded_stair").contains(Kind.GOAL));
        assertEquals(
                6, kinds(rooms, "glyph_gallery").stream().filter(k -> k == Kind.GLYPH).count());
        assertEquals(5, kinds(rooms, "ring_shaft").stream().filter(k -> k == Kind.RING).count());
        assertTrue(kinds(rooms, "drowned_barracks").contains(Kind.MOB));
        assertTrue(kinds(rooms, "treasure_vault").contains(Kind.CHEST));
        assertTrue(kinds(rooms, "warden_crypt").contains(Kind.ELITE));
        assertTrue(kinds(rooms, "warden_crypt").contains(Kind.CHEST));
        assertEquals("throne_room", names.getLast(), "the finale stays the last room");
        // Boss halls: an arena marker on the deck at the water surface, the final one a chest
        for (String hall : List.of("warden_cistern", "throne_hall")) {
            assertEquals(1, kinds(rooms, hall).stream().filter(k -> k == Kind.ARENA).count(), hall);
        }
        assertTrue(kinds(rooms, "throne_hall").contains(Kind.CHEST));
    }

    private static List<Kind> kinds(Map<String, RoomCanvas> rooms, String room) {
        return rooms.get(room).markers().stream().map(DungeonMarker::kind).toList();
    }
}
