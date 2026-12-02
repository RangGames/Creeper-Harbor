package wiki.creeper.harbor.tools.dungeon;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates the dungeon room structures
 * (content/structures/dungeon/&lt;dungeon&gt;/&lt;room&gt;.nbt, {@code ./gradlew
 * dungeonStructures}). Output is deterministic, so a test can check the committed files are up to
 * date. A room rebuilt in game can replace a file (save it with a structure block and keep the DATA
 * markers); the generator then must not be run for that dungeon again.
 */
public final class DungeonStructures {

    private DungeonStructures() {}

    /** Dungeon name → rooms (structure name → canvas). */
    public static Map<String, Map<String, RoomCanvas>> all() {
        Map<String, Map<String, RoomCanvas>> out = new LinkedHashMap<>();
        out.put("sunken_palace", SunkenPalace.rooms());
        return out;
    }

    /** Structure path under content/structures/ (no extension), as dungeons/*.yml refer to it. */
    public static String path(String dungeon, String room) {
        return "dungeon/" + dungeon + "/" + room;
    }

    /** Writes every structure; returns the written files. */
    public static List<Path> write(Path contentDir) throws IOException {
        List<Path> written = new ArrayList<>();
        for (var dungeon : all().entrySet()) {
            for (var room : dungeon.getValue().entrySet()) {
                Path file =
                        contentDir
                                .resolve("structures")
                                .resolve(path(dungeon.getKey(), room.getKey()) + ".nbt");
                Files.createDirectories(file.getParent());
                Files.write(file, room.getValue().toNbt());
                written.add(file);
            }
        }
        return written;
    }
}
