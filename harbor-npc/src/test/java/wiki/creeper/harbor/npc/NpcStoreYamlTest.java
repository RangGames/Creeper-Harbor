package wiki.creeper.harbor.npc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.yaml.EntryYaml;
import wiki.creeper.harbor.npc.editor.NpcStore;

/** In-game NPC placement writes entries that read back the same and keep other entries intact. */
class NpcStoreYamlTest {

    private static final String FILE =
            """
            # 머리 주석
            - id: npc/a
              name: "<gold>가"
              location: {world: harbor_main, x: 1.5, y: 64, z: 2.5, yaw: 180}
              dialog: dialog/a   # 대화

            # 다음 NPC
            - id: npc/b
              name: 나
              location: {world: harbor_main, x: 0, y: 64, z: 0}
            """;

    @Test
    void movedLocationRoundTrips() {
        Map<String, Object> a = new LinkedHashMap<>(EntryYaml.read(FILE, "npc/a").orElseThrow());
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("world", "harbor_main");
        location.put("x", 10.25);
        location.put("y", 65.0);
        location.put("z", -3.5);
        location.put("yaw", 90.0);
        a.put("location", location);
        a.put("skin", "harbor:entity/npc/a");
        String out = EntryYaml.replace(FILE, "npc/a", NpcStore.preview(a));

        Map<String, Object> back = EntryYaml.read(out, "npc/a").orElseThrow();
        assertEquals("<gold>가", back.get("name"));
        assertEquals("harbor:entity/npc/a", back.get("skin"));
        assertEquals("dialog/a", back.get("dialog"));
        @SuppressWarnings("unchecked")
        Map<String, Object> loc = (Map<String, Object>) back.get("location");
        assertEquals("10.25", String.valueOf(loc.get("x")));
        assertEquals("-3.5", String.valueOf(loc.get("z")));
        // the other entry and its header comment stay
        assertTrue(out.contains("# 다음 NPC\n- id: npc/b"));
        assertTrue(out.startsWith("# 머리 주석\n"));
    }

    @Test
    void newEntryAppendsAndRemoves() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", "npc/c");
        c.put("name", "다");
        c.put("location", Map.of("world", "harbor_main"));
        String out = EntryYaml.replace(FILE, "npc/c", NpcStore.preview(c));
        assertTrue(EntryYaml.contains(out, "harbor:npc/c"));
        String removed = EntryYaml.remove(out, "npc/c");
        assertFalse(EntryYaml.contains(removed, "npc/c"));
        assertTrue(EntryYaml.contains(removed, "npc/b"));
    }
}
