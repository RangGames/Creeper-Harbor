package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.Groggy;
import wiki.creeper.harbor.fishing.api.TensionSession;

/**
 * Counter → groggy (proposed, {@link BossDef.Counter}). Watches the patterns that declare a counter
 * and, when players pull it off in the counter phase, cancels the pattern (no damage) and staggers
 * the boss: no new patterns, the weak point open for the whole window, armor parts softened, and
 * the boss stops swimming.
 *
 * <ul>
 *   <li>captain_dodge: the charge telegraph ends with the captain's dodge input in
 *   <li>anchors_hold: every raised anchor line was in the safe band for {@code hold} of the
 *       telegraph ({@link #sample} counts it each tick)
 *   <li>harpoon_weak: {@code hits} weakpoint hits while one of the pattern's telegraphs is up
 *       ({@link #harpoonHit}); interrupts the pattern at once
 * </ul>
 *
 * <p>Hooks for hit feedback: {@link #groggy()}, {@link #groggyUntil()}, {@link #cause()}, and
 * {@link #onStagger} / {@link #onRecover} where a stagger begins and ends. Main thread only.
 */
final class BossStagger {

    private final Encounter e;
    private final Groggy groggy = new Groggy();

    /** harpoon_weak hits during the current wind-up, by pattern ID. */
    private final Map<String, Integer> hits = new HashMap<>();

    /** End of the groggy window that opens the fight right after the hook (proposed). */
    private long openingUntil = -1;

    /** Groggy windows so far (the first ones get a camera shot). */
    int staggers;

    BossStagger(Encounter e) {
        this.e = e;
    }

    // ------------------------------------------------------------------ Queries

    /** Whether the boss is groggy now (counter phase only). */
    boolean groggy() {
        return e.fight.state() == EncounterState.COUNTER && groggy.active(e.mgr.now());
    }

    /** Tick the groggy window ends (−1 if not groggy). */
    long groggyUntil() {
        return groggy() ? groggy.until() : -1;
    }

    /** Whether the current groggy window is the one right after the hook (double damage). */
    boolean opening() {
        return groggy() && e.mgr.now() < openingUntil;
    }

    /**
     * Hooked (proposed): the boss is hauled out of the water and lies stunned for a moment, so the
     * fight opens with a burst of damage.
     */
    void openingGroggy(long now, int ticks) {
        if (ticks <= 0) {
            return;
        }
        groggy.start(now, ticks, BossDef.CounterBy.ANCHORS_HOLD);
        openingUntil = now + ticks;
        e.patterns.cancelAll();
        e.patterns.delay(groggy.until() + e.bb.groggyRecoverTicks());
        e.combat.exposeWeak(now, ticks);
        e.hud.titleAll("boss.opening.title", "boss.opening.subtitle");
        e.fx.feedback.groggyStart();
    }

    /** A signature mechanic staggered the boss (proposed: dragged out of its hole, struck). */
    void mechanicGroggy(long now, int ticks, String messageKey, @Nullable Member by) {
        if (ticks <= 0 || groggy() || e.fight.state() != EncounterState.COUNTER) {
            return;
        }
        e.counters++;
        staggers++;
        if (by != null) {
            by.evasion += 1;
            by.activity(now);
        }
        groggy.start(now, ticks, BossDef.CounterBy.HARPOON_WEAK);
        e.patterns.cancelAll();
        e.patterns.delay(groggy.until() + e.bb.groggyRecoverTicks());
        e.combat.exposeWeak(now, ticks);
        e.broadcast(
                messageKey,
                Placeholder.component("boss", e.bossName()),
                Placeholder.unparsed("player", by == null ? "" : by.name));
        onStagger();
    }

    /** How the boss was countered into the current or last groggy window (null if never). */
    BossDef.@Nullable CounterBy cause() {
        return groggy.cause();
    }

    // ------------------------------------------------------------------ Pattern flow

    /** The first shot of a pattern was laid: a new wind-up, hit counts start over. */
    void patternStarted(BossDef.PatternDef pattern) {
        hits.remove(pattern.id());
    }

    /**
     * Counter phase, every tick: true while groggy (no new pattern). Announces the recovery once.
     */
    boolean holding(long now) {
        if (groggy.active(now)) {
            return true;
        }
        if (groggy.ended(now)) {
            onRecover();
        }
        return false;
    }

    /** Every tick per live telegraph: anchors_hold samples the anchor lines. */
    void sample(Telegraph t) {
        BossDef.Counter c = t.pattern.counter();
        if (c == null || c.by() != BossDef.CounterBy.ANCHORS_HOLD || !counting()) {
            return;
        }
        int active = 0;
        int safe = 0;
        for (Member m : e.members.values()) {
            TensionSession s = m.session;
            if (s != null && s.isActive() && !s.paused()) {
                active++;
                if (e.anchors.inSafe(s)) {
                    safe++;
                }
            }
        }
        if (active > 0 && safe == active) {
            t.heldTicks++;
        }
    }

    /**
     * A telegraph ended. If its pattern was countered the boss goes groggy and the caller skips the
     * pattern's effect.
     *
     * @return true if countered
     */
    boolean countered(Telegraph t, long now) {
        BossDef.Counter c = t.pattern.counter();
        if (c == null || !counting()) {
            return false;
        }
        boolean ok =
                switch (c.by()) {
                    case CAPTAIN_DODGE -> t.chargeSide != null && t.evaded;
                    case ANCHORS_HOLD ->
                            Groggy.held(
                                    t.heldTicks,
                                    t.end - t.start,
                                    c.hold() > 0 ? c.hold() : e.bb.anchorHold());
                    case HARPOON_WEAK -> false;
                };
        if (!ok) {
            return false;
        }
        Member credit = null;
        if (c.by() == BossDef.CounterBy.CAPTAIN_DODGE) {
            UUID h = e.stations.helm();
            credit = h == null ? null : e.members.get(h);
        }
        stagger(t.pattern, c, now, credit);
        return true;
    }

    /** A harpoon hit landed on a part (counter phase): may interrupt a winding-up pattern. */
    void harpoonHit(Player p, Member m, BossDef.@Nullable Part part, long now) {
        if (part == null || !part.weakpoint() || !counting() || groggy.active(now)) {
            return;
        }
        for (Telegraph t : e.patterns.active()) {
            BossDef.Counter c = t.pattern.counter();
            if (c == null || c.by() != BossDef.CounterBy.HARPOON_WEAK) {
                continue;
            }
            int need = c.hits() > 0 ? c.hits() : e.bb.interruptHits();
            int n = hits.merge(t.pattern.id(), 1, Integer::sum);
            if (n >= need) {
                stagger(t.pattern, c, now, m);
            } else {
                e.mgr.api()
                        .ui()
                        .actionBar(
                                p,
                                e.msg(
                                        "boss.groggy.progress",
                                        Placeholder.unparsed("count", String.valueOf(n)),
                                        Placeholder.unparsed("need", String.valueOf(need))));
            }
            return;
        }
    }

    /** Whether this pattern can be countered right now (the warning shows how). */
    boolean counterable(BossDef.PatternDef pattern) {
        return pattern.counter() != null && counting();
    }

    /** Warning line for a pattern: adds how to counter it in the counter phase. */
    Component warn(BossDef.PatternDef pattern, Component name) {
        BossDef.Counter c = pattern.counter();
        if (c == null || !counting()) {
            return e.msg("boss.pattern.warn", Placeholder.component("pattern", name));
        }
        return e.msg(
                "boss.pattern.warn_counter",
                Placeholder.component("pattern", name),
                Placeholder.component("hint", e.msg("boss.counter_hint." + c.by().key())));
    }

    /** Ends the window at once (final tug-of-war, encounter end). */
    void clear() {
        groggy.clear();
        hits.clear();
        openingUntil = -1;
    }

    // ------------------------------------------------------------------ Stagger

    private boolean counting() {
        return !e.finished() && e.fight.state() == EncounterState.COUNTER;
    }

    private void stagger(
            BossDef.PatternDef pattern, BossDef.Counter c, long now, @Nullable Member by) {
        hits.clear();
        e.counters++;
        staggers++;
        if (c.by() == BossDef.CounterBy.CAPTAIN_DODGE) {
            e.combat.posture.reset();
        }
        if (by != null) {
            by.evasion += 1;
            by.activity(now);
            e.worldBoss.activity(by.uuid, now);
        }
        groggy.start(now, c.groggyTicks(), c.by());
        e.patterns.cancelAll();
        e.patterns.delay(groggy.until() + e.bb.groggyRecoverTicks());
        e.combat.exposeWeak(now, c.groggyTicks());
        String message = c.message();
        e.broadcast(
                "boss.groggy." + (message != null ? message : c.by().key()),
                Placeholder.component("boss", e.bossName()),
                Placeholder.component(
                        "pattern", MiniMessage.miniMessage().deserialize(pattern.name())),
                Placeholder.unparsed("player", by == null ? "" : by.name),
                Placeholder.unparsed(
                        "seconds", String.valueOf(Math.round(c.groggyTicks() / 2.0) / 10.0)));
        onStagger();
    }

    /**
     * The boss was just staggered. Presentation lives here so hit feedback (flinch, hit-stop) can
     * join it.
     */
    private void onStagger() {
        e.hud.titleAll("boss.groggy.title", "boss.groggy.subtitle");
        if (staggers <= e.bb.tuning().cameraGroggyShots()) {
            e.camera.shot(BossCamera.Shot.GROGGY);
        }
        // Heavy stagger: long hit-stop, recoil with the head up, stagger flash and shake
        e.fx.feedback.groggyStart();
    }

    /** The groggy window ended. */
    private void onRecover() {
        if (!counting()) {
            return;
        }
        Component c = e.msg("boss.groggy.end", Placeholder.component("boss", e.bossName()));
        for (Player p : e.def.isWorld() ? e.viewers() : e.onlinePlayers()) {
            e.mgr.api().ui().actionBar(p, c);
        }
    }
}
