package wiki.creeper.harbor.tools.wildlife;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Prototype GROUPS·BEHAVE → behaviours.yml. */
class BehaviourImporterTest {

    private static final String PROTO =
            """
            GROUPS = {
                'active': dict(sp=9, idle=2, idle_steps=20, base=0.25),   # dart type
                'lazy':   dict(sp=5, idle=8, idle_steps=60, base=-0.3),
            }
            # (group, speed, reps, motion, particle)
            BEHAVE = {
                'dart': ('active', 1.6, 1, None, 'bubble'),
                'leap': ('active', 0.4, 1, [0, 0.65, 0], 'splash'),
                'bask': ('lazy', -0.8, 2, None, None),
            }
            """;

    private static final String YAML =
            """
            # header
            groups:
              active: {special_pct: 9, idle_pct: 2, idle_sec: 2, speed_base: 0.25, threat_radius: 10}

            actions:
              dart:     {group: active, speed_delta: 1.6, reps: 1, particle: bubble, threat: true}
              bask:     {group: lazy, speed_delta: -0.85, reps: 2}  # 문서 값
              leap:     {group: active, speed_delta: 0.3, reps: 1, impulse: [0, 0.65, 0], particle: splash}  # doc
              custom:   {group: lazy, speed_delta: -0.5, reps: 1}
            """;

    @Test
    void readsThePrototypeTables() {
        var groups = BehaviourImporter.groups(PROTO);
        assertEquals(6.0, groups.get("lazy").get("idle_sec"));
        assertEquals(-0.3, groups.get("lazy").get("speed_base"));
        var actions = BehaviourImporter.actions(PROTO, 1.0);
        assertEquals(List.of(0.0, 0.65, 0.0), actions.get("leap").get("impulse"));
        assertTrue(!actions.get("bask").containsKey("particle"));
    }

    @Test
    void mergeKeepsValuesAndAddsMissing(@TempDir Path dir) throws Exception {
        Path proto = Files.writeString(dir.resolve("build_pack.py"), PROTO);
        Path yaml = Files.writeString(dir.resolve("behaviours.yml"), YAML);
        var report = BehaviourImporter.run(proto, yaml, false, 1.0);
        String out = Files.readString(yaml);
        assertEquals(List.of("groups.lazy"), report.added());
        assertEquals(
                List.of(
                        "actions.bask.speed_delta: 파일 -0.85 / 시제품 -0.8",
                        "actions.leap.speed_delta: 파일 0.3 / 시제품 0.4"),
                report.differences());
        assertEquals(List.of("actions.custom"), report.extra());
        assertTrue(
                out.contains(
                        "speed_delta: 0.3, reps: 1, impulse: [0, 0.65, 0], particle: splash}  # doc"));
        assertTrue(
                out.contains(
                        "  lazy: {special_pct: 5, idle_pct: 8, idle_sec: 6, speed_base: -0.3}"));
        assertTrue(out.contains("bask:     {group: lazy, speed_delta: -0.85, reps: 2}  # 문서 값"));
        assertTrue(out.contains("threat: true}"));
    }

    @Test
    void replaceOverwritesOnlyThePrototypeFields(@TempDir Path dir) throws Exception {
        Path proto = Files.writeString(dir.resolve("build_pack.py"), PROTO);
        Path yaml = Files.writeString(dir.resolve("behaviours.yml"), YAML);
        BehaviourImporter.run(proto, yaml, true, 1.0);
        String out = Files.readString(yaml);
        assertTrue(
                out.contains(
                        "  leap:     {group: active, speed_delta: 0.4, reps: 1, impulse: [0, 0.65, 0],"
                                + " particle: splash}  # doc"));
        assertTrue(out.contains("threat_radius: 10}"));
        // Lines marked as design document values are not replaced
        assertTrue(out.contains("bask:     {group: lazy, speed_delta: -0.85, reps: 2}  # 문서 값"));
    }
}
