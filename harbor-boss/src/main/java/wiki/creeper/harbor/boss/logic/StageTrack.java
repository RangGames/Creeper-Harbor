package wiki.creeper.harbor.boss.logic;

import java.util.ArrayList;
import java.util.List;
import wiki.creeper.harbor.boss.content.BossDef;

/**
 * HP-threshold stages of the counter phase (proposed, {@link BossDef.Stage}). Pure logic: tracks
 * which stages HP has reached and folds them into the current pattern pool, gap, weak interval and
 * shader theme. Entered stages stay entered even if HP is restored (failed tug-of-war).
 */
public final class StageTrack {

    private final BossDef.PhaseDef phase;
    private final int baseGapTicks;
    private final int baseWeakIntervalTicks;
    private final BossDef.FxTheme baseTheme;
    private int entered;
    private List<String> pool;
    private int gapTicks;
    private int weakIntervalTicks;
    private BossDef.FxTheme theme;
    private boolean enraged;

    /**
     * @param baseGapTicks the counter phase's gap before any stage (phase or type default)
     * @param baseWeakIntervalTicks the weak point interval before any stage
     */
    public StageTrack(
            BossDef.PhaseDef phase,
            int baseGapTicks,
            int baseWeakIntervalTicks,
            BossDef.FxTheme baseTheme) {
        this.phase = phase;
        this.baseGapTicks = baseGapTicks;
        this.baseWeakIntervalTicks = baseWeakIntervalTicks;
        this.baseTheme = baseTheme;
        fold();
    }

    /**
     * Enters every stage whose threshold HP has reached.
     *
     * @return the stages entered by this call, in order (empty most ticks)
     */
    public List<BossDef.Stage> advance(double hpRatio) {
        List<BossDef.Stage> stages = phase.stages();
        List<BossDef.Stage> out = new ArrayList<>();
        while (entered < stages.size() && hpRatio <= stages.get(entered).hpBelow()) {
            out.add(stages.get(entered));
            entered++;
        }
        if (!out.isEmpty()) {
            fold();
        }
        return out;
    }

    /** Jumps straight to a number of entered stages (world boss resume). */
    public void restore(int count) {
        entered = Math.clamp(count, 0, phase.stages().size());
        fold();
    }

    private void fold() {
        List<String> ids = new ArrayList<>(phase.patterns());
        int gap = baseGapTicks;
        int weak = baseWeakIntervalTicks;
        BossDef.FxTheme fx = baseTheme;
        boolean rage = false;
        for (BossDef.Stage s : phase.stages().subList(0, entered)) {
            ids.removeAll(s.remove());
            for (String id : s.patterns()) {
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
            if (s.patternGapTicks() > 0) {
                gap = s.patternGapTicks();
            }
            if (s.weakIntervalTicks() > 0) {
                weak = s.weakIntervalTicks();
            }
            BossDef.FxTheme stageFx = s.fx();
            if (stageFx != null) {
                fx = stageFx;
            }
            rage |= s.enraged();
        }
        pool = List.copyOf(ids);
        gapTicks = gap;
        weakIntervalTicks = weak;
        theme = fx;
        enraged = rage;
    }

    /** Number of stages entered (0 = none). */
    public int entered() {
        return entered;
    }

    /** Pattern IDs the boss picks from now. */
    public List<String> pool() {
        return pool;
    }

    public int gapTicks() {
        return gapTicks;
    }

    public int weakIntervalTicks() {
        return weakIntervalTicks;
    }

    public BossDef.FxTheme theme() {
        return theme;
    }

    /** Whether an entered stage set the enraged flag. */
    public boolean enraged() {
        return enraged;
    }
}
