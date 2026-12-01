package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossDef;

/** Counter-phase HP stages: thresholds, stacking pool edits, gap/weak/theme overrides. */
class StageTrackTest {

    private static final BossDef.FxTheme BASE = BossDef.FxTheme.DEFAULT;
    private static final BossDef.FxTheme DARK =
            new BossDef.FxTheme(0x112233, 0x445566, 0xFF0000, true, true, 0.7);

    private static StageTrack track() {
        var s1 =
                new BossDef.Stage(
                        0.7, List.of("volley"), List.of("barrage"), 80, 0, -1, "boil", false, null);
        var s2 =
                new BossDef.Stage(
                        0.4, List.of("surge"), List.of("spit"), 70, 200, 60, null, true, DARK);
        var phase =
                new BossDef.PhaseDef(
                        BossDef.PhaseKind.COUNTER,
                        0,
                        List.of("spit", "barrage", "dive"),
                        0,
                        0,
                        0,
                        0,
                        BossDef.Qte.DEFAULT,
                        List.of(s1, s2));
        return new StageTrack(phase, 100, 240, BASE);
    }

    @Test
    void startsWithThePhase() {
        StageTrack t = track();
        assertEquals(List.of("spit", "barrage", "dive"), t.pool());
        assertEquals(100, t.gapTicks());
        assertEquals(240, t.weakIntervalTicks());
        assertEquals(BASE, t.theme());
        assertFalse(t.enraged());
        assertTrue(t.advance(0.71).isEmpty());
    }

    @Test
    void stagesStackInOrder() {
        StageTrack t = track();
        assertEquals(1, t.advance(0.7).size());
        assertEquals(List.of("spit", "dive", "volley"), t.pool());
        assertEquals(80, t.gapTicks());
        assertEquals(240, t.weakIntervalTicks());
        assertTrue(t.advance(0.6).isEmpty());
        assertEquals(1, t.advance(0.39).size());
        assertEquals(List.of("dive", "volley", "surge"), t.pool());
        assertEquals(70, t.gapTicks());
        assertEquals(200, t.weakIntervalTicks());
        assertEquals(DARK, t.theme());
        assertTrue(t.enraged());
        assertEquals(2, t.entered());
    }

    @Test
    void oneBigHitEntersEveryCrossedStageAndHealingDoesNotUndo() {
        StageTrack t = track();
        assertEquals(2, t.advance(0.3).size());
        assertTrue(t.advance(0.9).isEmpty());
        assertEquals(2, t.entered());
        assertTrue(t.enraged());
    }

    @Test
    void restoreJumpsToAStage() {
        StageTrack t = track();
        t.restore(1);
        assertEquals(List.of("spit", "dive", "volley"), t.pool());
        assertEquals(1, t.advance(0.4).size());
    }
}
