package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.DungeonMarker.MobType;
import wiki.creeper.harbor.boss.logic.GlyphSequence.Press;

class DungeonLogicTest {

    @Test
    void markerParsing() {
        assertEquals(Kind.SPAWN, DungeonMarker.parse("spawn").orElseThrow().kind());
        assertEquals("90", DungeonMarker.parse("spawn 90").orElseThrow().arg());
        assertEquals(3, DungeonMarker.parse("  GLYPH   3 ").orElseThrow().index());
        assertEquals(MobType.DROWNED, DungeonMarker.parse("mob drowned").orElseThrow().mobType());
        assertEquals(
                MobType.ELDER_GUARDIAN,
                DungeonMarker.parse("elite elder_guardian").orElseThrow().mobType());
        assertTrue(DungeonMarker.parse("glyph").isEmpty());
        assertTrue(DungeonMarker.parse("ring 0").isEmpty());
        assertTrue(DungeonMarker.parse("mob zombie").isEmpty());
        assertTrue(DungeonMarker.parse("").isEmpty());
        assertTrue(DungeonMarker.parse("loot_chest").isEmpty());
    }

    @Test
    void markerMetadataRoundTrip() {
        for (String s :
                List.of(
                        "spawn",
                        "air",
                        "gate",
                        "goal",
                        "glyph 2",
                        "ring 5",
                        "mob guardian",
                        "chest west")) {
            assertEquals(s, DungeonMarker.parse(s).orElseThrow().metadata());
        }
    }

    @Test
    void glyphSequence() {
        GlyphSequence seq = new GlyphSequence(List.of(3, 1, 4, 2));
        assertEquals(Press.CORRECT, seq.press(3));
        assertEquals(Press.REPEAT, seq.press(3));
        assertEquals(Press.WRONG, seq.press(4));
        assertEquals(0, seq.progress());
        assertEquals(Press.CORRECT, seq.press(3));
        assertEquals(Press.CORRECT, seq.press(1));
        assertEquals(Press.CORRECT, seq.press(4));
        assertFalse(seq.solved());
        assertEquals(Press.SOLVED, seq.press(2));
        assertTrue(seq.solved());
        assertEquals(Press.REPEAT, seq.press(1));
    }

    @Test
    void glyphShuffleIsSeeded() {
        List<Integer> glyphs = List.of(4, 2, 3, 1);
        assertEquals(
                GlyphSequence.shuffled(glyphs, 42).order(),
                GlyphSequence.shuffled(glyphs, 42).order());
        assertEquals(
                List.of(1, 2, 3, 4),
                GlyphSequence.shuffled(glyphs, 7).order().stream().sorted().toList());
    }

    @Test
    void oxygen() {
        assertEquals(89, OxygenGauge.step(90, 90, true, false, true, 6, 2), 1e-9);
        assertEquals(88, OxygenGauge.step(90, 90, true, false, false, 6, 2), 1e-9);
        assertEquals(56, OxygenGauge.step(50, 90, true, true, false, 6, 2), 1e-9);
        assertEquals(90, OxygenGauge.step(88, 90, false, false, false, 6, 2), 1e-9);
        assertEquals(0, OxygenGauge.step(1, 90, true, false, false, 6, 2), 1e-9);
    }
}
