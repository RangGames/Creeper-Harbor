package wiki.creeper.harbor.boss.encounter;

import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.StageTrack;

/**
 * HP-threshold stages of the counter phase (proposed, {@link BossDef.Stage}): when HP reaches a
 * stage the boss stops attacking for a moment, roars, announces it, and from then on picks from the
 * stage's pattern pool with its gap, weak interval and shader theme. Owned by {@link
 * PatternTelegraphs}. Main thread only.
 */
final class CounterStages {

    private final Encounter e;
    private @Nullable StageTrack track;

    CounterStages(Encounter e) {
        this.e = e;
    }

    /** Built on first use: the encounter's definition is not set yet when this is constructed. */
    private StageTrack track() {
        StageTrack t = track;
        if (t == null) {
            BossDef.PhaseDef counter = e.def.phase(BossDef.PhaseKind.COUNTER).orElseThrow();
            int gap =
                    counter.patternGapTicks() > 0
                            ? counter.patternGapTicks()
                            : e.bb.patternGapTicks(e.def.type());
            int weak =
                    counter.weakIntervalTicks() > 0
                            ? counter.weakIntervalTicks()
                            : e.bb.weakIntervalTicks();
            t = new StageTrack(counter, gap, weak, e.def.fx());
            track = t;
        }
        return t;
    }

    /**
     * Enters stages HP has reached (counter phase, every tick). Several stages crossed by one big
     * hit are all applied, the presentation plays once for the last.
     */
    void check(long now) {
        List<BossDef.Stage> entered = track().advance(e.fight.hpRatio());
        if (entered.isEmpty()) {
            return;
        }
        BossDef.Stage s = entered.getLast();
        String message = s.message();
        String group = message == null ? "boss.phase.enrage" : "boss.stage." + message;
        if (e.catfish.enabled()) group = s.enraged() ? "raft.rage" : "raft.boil";
        e.hud.titleAll(group + ".title", group + ".subtitle");
        e.broadcast(group + ".chat", Placeholder.component("boss", e.bossName()));
        e.bossRig.roar();
        e.fx.phase();
        e.fx.shake(0.8);
        // The new theme (if the stage has one) washes over the arena from the boss
        e.fx.stageSurge(track().theme().primary(), e.bb.stageSurgeTicks());
        int pause = s.pauseTicks() >= 0 ? s.pauseTicks() : e.bb.stagePauseTicks();
        e.patterns.delay(now + pause);
        if (!e.catfish.enabled()) e.camera.shot(BossCamera.Shot.STAGE);
    }

    /** Counter pattern IDs to pick from now. */
    List<String> pool() {
        return track().pool();
    }

    int gapTicks() {
        return track().gapTicks();
    }

    int weakIntervalTicks() {
        return track().weakIntervalTicks();
    }

    /** Shader theme now (the boss theme until a stage with {@code fx:} is entered). */
    BossDef.FxTheme theme() {
        return track().theme();
    }

    boolean enraged() {
        return track().enraged();
    }

    /** Number of stages entered so far (0 = none). */
    int entered() {
        return track().entered();
    }
}
