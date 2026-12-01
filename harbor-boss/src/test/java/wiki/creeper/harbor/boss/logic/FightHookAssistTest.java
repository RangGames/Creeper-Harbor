package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.EncounterState;

/** Crew help on the hook gauge ({@link Fight#assistHook}). */
class FightHookAssistTest {

    private static final Fight.Rules RULES =
            new Fight.Rules(600, 100, 200, 0.5, 0.05 / 20, 0.2, 2, 2, 0.2, 6000, 1200);

    private static final Fight.Inputs SAFE = new Fight.Inputs(1, 1, false, false);
    private static final Fight.Inputs HELD = new Fight.Inputs(0, 1, false, false);

    private long now;

    private Fight hooked() {
        Fight f = new Fight(RULES, 1000, 100);
        now = 0;
        f.begin(now);
        f.allReady();
        run(f, 100, Fight.Inputs.IDLE);
        assertEquals(EncounterState.HOOK, f.state());
        return f;
    }

    private void run(Fight f, int ticks, Fight.Inputs in) {
        for (int i = 0; i < ticks; i++) {
            f.tick(++now, in);
        }
    }

    @Test
    void countsOnlyWhileALineIsHeld() {
        Fight f = hooked();
        run(f, 1, Fight.Inputs.IDLE);
        double before = f.hookGauge();
        assertEquals(0, f.assistHook(0.1, new ArrayList<>()));
        assertEquals(before, f.hookGauge(), 1e-9);
        // A raised line outside the safe band still counts as held
        run(f, 1, HELD);
        assertEquals(0.1, f.assistHook(0.1, new ArrayList<>()), 1e-9);
    }

    @Test
    void addsGaugeAndCanFinishTheHook() {
        Fight f = hooked();
        run(f, 180, SAFE); // 90%
        List<Fight.Transition> out = new ArrayList<>();
        double gain = f.assistHook(0.25, out);
        assertEquals(0.1, gain, 1e-6);
        assertEquals(EncounterState.COUNTER, f.state());
        assertEquals("hooked", out.getFirst().cause());
        // Nothing outside the hook phase
        assertEquals(0, f.assistHook(0.1, new ArrayList<>()));
    }

    @Test
    void ignoresNonPositiveAmounts() {
        Fight f = hooked();
        run(f, 10, SAFE);
        double before = f.hookGauge();
        assertEquals(0, f.assistHook(-0.5, new ArrayList<>()));
        assertEquals(0, f.assistHook(0, new ArrayList<>()));
        assertEquals(before, f.hookGauge(), 1e-9);
        assertTrue(before > 0);
    }
}
