package wiki.creeper.harbor.tools;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.tools.arena.BossArenas;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas;

/**
 * The committed boss arenas are what the generator makes (run ./gradlew dungeonStructures after
 * changing one), the boss definitions point at them with the right origin, and the deck points of
 * the definitions have a floor and head room.
 */
class BossArenasTest {

    private static final Path CONTENT = Path.of("../content");

    private static final Pattern STRUCTURE =
            Pattern.compile(
                    "structure: \\{file: boss/([a-z0-9_]+), origin: \\[(-?\\d+), (-?\\d+),"
                            + " (-?\\d+)]}");

    @Test
    void committedFilesAreUpToDate() throws IOException {
        for (var arena : BossArenas.all().entrySet()) {
            Path file =
                    CONTENT.resolve("structures").resolve(BossArenas.path(arena.getKey()) + ".nbt");
            assertTrue(Files.isRegularFile(file), "missing " + file);
            assertArrayEquals(
                    arena.getValue().canvas().toNbt(),
                    Files.readAllBytes(file),
                    file + " is stale: run ./gradlew dungeonStructures");
        }
    }

    @Test
    void bossDefinitionsUseTheGeneratedOrigins() throws IOException {
        Map<String, BossArenas.Arena> arenas = BossArenas.all();
        Set<String> used = new HashSet<>();
        try (Stream<Path> files = Files.list(CONTENT.resolve("bosses"))) {
            for (Path file : files.toList()) {
                Matcher m = STRUCTURE.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    BossArenas.Arena arena = arenas.get(m.group(1));
                    assertNotNull(arena, file + ": unknown arena " + m.group(1));
                    assertEquals(
                            arena.origin(),
                            List.of(
                                    Integer.parseInt(m.group(2)),
                                    Integer.parseInt(m.group(3)),
                                    Integer.parseInt(m.group(4))),
                            file + ": origin of " + m.group(1));
                    used.add(m.group(1));
                }
            }
        }
        assertEquals(arenas.keySet(), used, "every arena is used by a boss");
    }

    @Test
    void deckPointsHaveFloorAndHeadRoom() {
        // Spawn, helm and repair spots of bosses/*.yml (x, z relative to the slot center)
        int[][] points = {
            {0, 0}, {0, 3}, {0, 4}, {-2, 0}, {2, 0}, {-2, 2}, {2, 2}, {0, -2}, {-3, 0}, {3, 0},
            {-3, 3}, {3, 3}, {0, -3}, {-3, -3}, {3, -3}
        };
        for (var arena : BossArenas.all().entrySet()) {
            for (int[] p : points) {
                String at = arena.getKey() + " " + p[0] + "," + p[1];
                assertNotEquals(RoomCanvas.VOID, arena.getValue().at(p[0], 0, p[1]), at);
                assertEquals(RoomCanvas.VOID, arena.getValue().at(p[0], 1, p[1]), at);
                assertEquals(RoomCanvas.VOID, arena.getValue().at(p[0], 2, p[1]), at);
            }
        }
    }
}
