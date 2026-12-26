package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.content.BossFeel;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.Posture;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.RigHit;
import wiki.creeper.harbor.core.api.RigInstance;

/**
 * Boss damage: rig part click and harpoon hit detection, the posture gauge that opens the weak
 * point (proposed) and the slow timed weak point kept as a fallback. Main thread only.
 */
final class HarpoonCombat {

    private final Encounter e;
    private double weakTimer;
    private boolean weakExposed;
    private long weakUntil = -1;

    /** Crew pressure on the boss: full opens the weak point (proposed). */
    final Posture posture = new Posture();

    /** Anchors hoisted the boss in this weak window already (proposed). */
    private boolean hoisted;

    private int hoistTicks;

    HarpoonCombat(Encounter e) {
        this.e = e;
    }

    boolean weakExposed() {
        return weakExposed;
    }

    // ------------------------------------------------------------------ Weak point exposure

    void resetWeakTimer() {
        weakTimer = 0;
    }

    void tickWeak(long now, int anchorsSafe) {
        var bb = e.bb;
        var t = bb.tuning();
        BossDef.PhaseDef counter = e.def.phase(BossDef.PhaseKind.COUNTER).orElseThrow();
        // The phase's interval, or the one a counter stage set; only a slow fallback now that the
        // crew opens the weak point by breaking the boss's posture (proposed)
        int interval =
                (int) Math.round(e.patterns.stages.weakIntervalTicks() * t.weakFallbackMult());
        int length = counter.weakTicks() > 0 ? counter.weakTicks() : bb.weakTicks();
        Posture.Rules rules = t.postureRules();
        if (weakExposed) {
            tickHoist();
            if (now >= weakUntil) {
                setWeak(false);
                weakTimer = 0;
            }
            return;
        }
        if (anchorsSafe > 0 && now % 20 == 0) {
            addPosture(t.postureAnchor() * anchorsSafe, now);
        }
        posture.tick(now, rules);
        if (posture.crossedStagger(rules)) {
            e.fx.feedback.bigImpact(e.bossRig.location(), 0.25);
            for (Player p : e.onlinePlayers()) {
                e.mgr.api().ui().actionBar(p, e.msg("boss.posture.stagger"));
            }
        }
        weakTimer += anchorsSafe > 0 ? bb.weakSafeSpeedup() : 1.0;
        if (weakTimer >= interval) {
            exposeWeak(now, length);
        }
    }

    /** Adds crew pressure; a full gauge opens the weak point (counter phase only). */
    void addPosture(double amount, long now) {
        if (e.fight.state() != EncounterState.COUNTER || weakExposed || e.stagger.groggy()) {
            return;
        }
        if (posture.add(amount, now)) {
            posture.reset();
            e.broadcast("boss.posture.broken", Placeholder.component("boss", e.bossName()));
            e.fx.feedback.bigImpact(e.bossRig.location(), 0.6);
            e.counters++;
            exposeWeak(now, e.bb.tuning().postureOpenTicks());
        }
    }

    /**
     * Anchors hoist the boss (proposed): every raised line held with Shift together for a moment
     * while the weak point is open keeps it open longer, once per window.
     */
    private void tickHoist() {
        if (hoisted) {
            return;
        }
        int lines = 0;
        int pulling = 0;
        for (Member m : e.members.values()) {
            var session = m.session;
            if (session != null && session.isActive() && !session.paused() && m.present()) {
                lines++;
                if (m.input.sneak()) {
                    pulling++;
                }
            }
        }
        hoistTicks = lines > 0 && pulling == lines ? hoistTicks + 1 : 0;
        if (hoistTicks >= e.bb.tuning().hoistHoldTicks()) {
            hoisted = true;
            weakUntil += e.bb.tuning().hoistExtraTicks();
            e.broadcast("boss.roles.hoisted");
            e.fx.feedback.bigImpact(e.bossRig.location(), 0.35);
            e.ship.jolt(0.25);
        }
    }

    /**
     * Opens the weak point for ticks (the timer, or a pattern with expose_weak). An open window is
     * only lengthened.
     */
    void exposeWeak(long now, int length) {
        if (weakExposed) {
            weakUntil = Math.max(weakUntil, now + length);
            return;
        }
        hoisted = false;
        hoistTicks = 0;
        posture.reset();
        weakUntil = now + length;
        setWeak(true);
        e.fx.weakOpened();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null && m.present() && !e.fx.prompts.show(p, FxBus.P_WEAK, 0, length)) {
                e.mgr.api()
                        .ui()
                        .title(
                                p,
                                Component.empty(),
                                EncounterHud.subtitle(e.msg("boss.weak.exposed")),
                                Duration.ZERO,
                                Duration.ofMillis(length * 50L),
                                Duration.ofMillis(200));
            }
        }
    }

    void setWeak(boolean on) {
        weakExposed = on;
        RigInstance r = e.bossRig.instance();
        if (r == null) {
            return;
        }
        for (BossDef.Part part : e.def.parts()) {
            if (part.weakpoint()) {
                r.setPartGlow(e.bossRig.visibleBone(part.bone()), on);
            }
        }
    }

    // ------------------------------------------------------------------ Damage

    /**
     * Rig part click (Core RigHit). Left-click + harpoon = stab, right-click = hook a line on the
     * world boss.
     */
    void onRigHit(RigHit hit) {
        if (e.bossRig.hidden()) return;
        Player p = hit.player();
        if (e.catfish.enabled()) {
            if (!hit.attack()) e.catfish.interact(p, null);
            return;
        }
        Member m = e.members.get(p.getUniqueId());
        if (hit.attack()) {
            Optional<ItemDef> harpoon = e.mgr.items().harpoon(p.getInventory().getItemInMainHand());
            if (harpoon.isEmpty()) {
                return;
            }
            if (m == null) {
                m = e.worldBoss.join(p, BossRole.HARPOONER);
            }
            if (m == null) {
                return;
            }
            long now = e.mgr.now();
            if (now - m.lastStab < e.bb.stabCooldownTicks()) {
                return;
            }
            m.lastStab = now;
            hit(p, m, harpoon.get(), hit.bone(), e.bb.stabMult());
            return;
        }
        // Right-click: anyone can hook a line on a world boss (up to the player cap)
        if (e.def.isWorld()
                && (e.fight.state() == EncounterState.HOOK
                        || e.fight.state() == EncounterState.COUNTER)) {
            Member w = m == null ? e.worldBoss.join(p, BossRole.ANCHOR) : m;
            if (w == null || w.session != null) {
                return;
            }
            long anchors = e.members.values().stream().filter(x -> x.session != null).count();
            if (anchors >= e.bb.worldMaxAnchors()) {
                e.send(p.getUniqueId(), "boss.world.anchors_full");
                return;
            }
            w.role = BossRole.ANCHOR;
            e.anchors.open(w);
        }
    }

    /** A harpoon throw hit a hitbox (trajectory hit detection in EncounterManager). */
    void harpoonHit(Player p, ItemDef harpoon, String bone) {
        Member m = e.members.get(p.getUniqueId());
        if (m == null) {
            m = e.worldBoss.join(p, BossRole.HARPOONER);
        }
        if (m != null) {
            hit(p, m, harpoon, bone, 1.0);
        }
    }

    private void hit(Player p, Member m, ItemDef harpoon, String bone, double mult) {
        if (e.catfish.enabled()) return;
        var bb = e.bb;
        var mgr = e.mgr;
        if (!m.canAct(mgr.now()) || !e.inArena(BossItems.loc(p))) {
            return;
        }
        var t = bb.tuning();
        boolean hook = e.fight.state() == EncounterState.HOOK;
        // Hook phase crew duty (proposed): a hit makes the boss flinch and helps the hook gauge,
        // and it still chips the boss behind its shield
        if (hook) {
            e.assist.harpoonHit(p, m);
        }
        if (!hook && e.fight.state() != EncounterState.COUNTER) {
            mgr.api()
                    .ui()
                    .actionBar(
                            p,
                            e.msg(
                                    e.fight.state() == EncounterState.FINAL_TUG
                                            ? "boss.hit.tug"
                                            : "boss.hit.not_hooked"));
            return;
        }
        BossDef.Part part = e.def.partByBone(bone).orElse(null);
        // A crew member floating in a gravity zone reaches the boss's back: any part is weak
        boolean reach = e.mechanic.weakReach(m);
        // Harpooner snipe (proposed): the staggering boss's weak point opens on a clean hit
        if (!hook
                && !weakExposed
                && m.role == BossRole.HARPOONER
                && part != null
                && part.weakpoint()
                && posture.staggering(t.postureRules())) {
            posture.reset();
            e.counters++;
            e.broadcast("boss.roles.sniped", Placeholder.unparsed("player", m.name));
            exposeWeak(mgr.now(), t.postureOpenTicks());
        }
        double partMult;
        boolean weak = false;
        if ((part != null && part.weakpoint() && weakExposed) || (reach && !hook)) {
            partMult = bb.weakMult() * (1 + BossItems.stat(harpoon, BossItems.STAT_WEAK_BONUS, 0));
            weak = true;
        } else if (part != null && part.armor()) {
            // A groggy boss's armor gives way (proposed)
            partMult = e.stagger.groggy() ? bb.groggyArmorMult() : bb.armorMult();
        } else {
            partMult = bb.normalMult() * e.affix.normalPartMult();
        }
        double base = BossItems.stat(harpoon, BossItems.STAT_HARPOON, bb.harpoonBaseDamage());
        double modifier = mgr.api().modifiers().apply(p.getUniqueId(), Encounter.BOSS_DAMAGE, 1.0);
        double situational = e.roles.damageMult();
        if (hook) {
            situational *= t.hookDamageMult();
        } else if (e.stagger.opening()) {
            situational *= t.openingDamageMult();
        }
        double amount = base * partMult * modifier * mult * situational;
        List<Fight.Transition> out = new ArrayList<>();
        double dealt = hook ? e.fight.chip(amount, t.hookHpFloor()) : e.fight.damage(amount, out);
        m.damage += dealt;
        e.fx.hud.hit(m.uuid, dealt);
        m.activity(mgr.now());
        e.worldBoss.activity(m.uuid, mgr.now());
        e.anchors.mirror();
        // Hit feedback: action bar, sounds, hit-stop, flinch, shakes, damage number
        e.fx.feedback.hit(
                p,
                bone,
                weak
                        ? BossFeel.Kind.WEAK
                        : part != null && part.armor() ? BossFeel.Kind.ARMOR : BossFeel.Kind.NORMAL,
                dealt);
        // A weakpoint hit during a wind-up may interrupt it (counter → groggy, proposed)
        e.stagger.harpoonHit(p, m, part, mgr.now());
        if (!weak) {
            addPosture(t.postureHit(part != null && part.armor()), mgr.now());
        }
        e.handle(out);
    }
}
