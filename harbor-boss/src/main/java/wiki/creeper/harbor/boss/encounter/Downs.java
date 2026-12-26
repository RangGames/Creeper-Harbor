package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.core.api.HarborSounds;

/**
 * Knock-downs and rescue (proposed). A player caught in the core of a telegraph, or who falls into
 * the water, lies on the deck unable to act: a crewmate holding Shift next to them picks them up,
 * otherwise they get up on their own after a while, and the ship takes damage for every player
 * lying down. Anchors holding a line are never knocked down (their line jolts instead). Main thread
 * only.
 */
final class Downs {

    private static final NamespacedKey FREEZE = new NamespacedKey("harbor", "boss_down");

    private final Encounter e;

    Downs(Encounter e) {
        this.e = e;
    }

    /** Knocks a member down. False if they are already down or the fight is not running. */
    boolean knockDown(Member m, Player p) {
        long now = e.mgr.now();
        if (!m.canAct(now)
                || p.isDead()
                || !e.inArena(BossItems.loc(p))
                || !e.fight.state().fighting()
                || e.def.isWorld()) {
            return false;
        }
        var t = e.bb.tuning();
        m.fallenUntil =
                now + (e.catfish.enabled() && e.onlinePlayers().size() == 1 ? 40 : t.downTicks());
        m.rescueTicks = 0;
        m.downs++;
        p.setPose(Pose.SWIMMING, true);
        freeze(p, true);
        p.setHealth(Math.max(1.0, p.getHealth()));
        p.setFireTicks(0);
        e.anchors.close(m);
        HarborSounds.playAt(BossItems.loc(p), "harbor:boss.down");
        e.mgr.api()
                .ui()
                .title(
                        p,
                        e.msg("boss.down.title"),
                        EncounterHud.subtitle(e.msg("boss.down.subtitle")),
                        Duration.ZERO,
                        Duration.ofMillis((m.fallenUntil - now) * 50L),
                        Duration.ofMillis(200));
        for (Member o : e.members.values()) {
            if (o != m && o.present()) {
                e.send(o.uuid, "boss.down.ally", Placeholder.unparsed("player", m.name));
            }
        }
        return true;
    }

    /** Every tick: rescue progress, ship damage while down, getting up. */
    void tick(long now) {
        // World-boss recoveries use the boat timer in Encounter.tick and never drain raid hull.
        if (e.def.isWorld()) return;
        var t = e.bb.tuning();
        for (Member m : e.members.values()) {
            if (m.fallenUntil < 0) {
                continue;
            }
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present()) {
                standUp(m, null);
                continue;
            }
            Member rescuer = rescuer(m, p, t.rescueRange());
            if (rescuer != null) {
                m.rescueTicks++;
                if (m.rescueTicks % 5 == 0) {
                    String bar = progress(m.rescueTicks, t.rescueTicks());
                    Player rp = Bukkit.getPlayer(rescuer.uuid);
                    if (rp != null) {
                        e.mgr.api()
                                .ui()
                                .actionBar(
                                        rp,
                                        e.msg(
                                                "boss.down.rescuing",
                                                Placeholder.unparsed("player", m.name),
                                                Placeholder.unparsed("bar", bar)));
                    }
                    e.mgr.api()
                            .ui()
                            .actionBar(
                                    p,
                                    e.msg(
                                            "boss.down.being_rescued",
                                            Placeholder.unparsed("player", rescuer.name),
                                            Placeholder.unparsed("bar", bar)));
                }
                if (m.rescueTicks >= t.rescueTicks()) {
                    recover(p, true);
                    standUp(m, rescuer);
                    continue;
                }
            } else if (m.rescueTicks > 0) {
                m.rescueTicks = Math.max(0, m.rescueTicks - 2);
            }
            if (now % 20 == 0) {
                p.getWorld()
                        .spawnParticle(
                                Particle.DUST_PLUME,
                                BossItems.loc(p).add(0, 0.4, 0),
                                3,
                                0.3,
                                0.1,
                                0.3,
                                0.01);
                if (!e.catfish.enabled()) hullDrain(t.downHullPerSecond());
                if (e.finished()) return;
            }
            if (now >= m.fallenUntil) {
                recover(p, false);
                if (e.catfish.enabled() && e.onlinePlayers().size() == 1)
                    BossItems.teleport(p, e.ground.landing());
                standUp(m, null);
            }
        }
    }

    private void recover(Player p, boolean rescued) {
        if (!e.catfish.enabled() || p.isDead() || !e.inArena(BossItems.loc(p))) return;
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null)
            p.setHealth(
                    wiki.creeper.harbor.boss.logic.RaftHunt.recovery(
                            p.getHealth(), max.getValue(), rescued));
    }

    private @Nullable Member rescuer(Member down, Player p, double range) {
        long now = e.mgr.now();
        for (Member o : e.members.values()) {
            if (o == down || !o.present() || o.fallen(now) || !o.input.sneak()) {
                continue;
            }
            Player op = Bukkit.getPlayer(o.uuid);
            if (op != null
                    && op.getWorld().equals(p.getWorld())
                    && BossItems.loc(op).distanceSquared(BossItems.loc(p)) <= range * range) {
                return o;
            }
        }
        return null;
    }

    private void hullDrain(int amount) {
        EncounterState s = e.fight.state();
        if (amount <= 0 || (s != EncounterState.HOOK && s != EncounterState.COUNTER)) {
            return;
        }
        List<Fight.Transition> out = new ArrayList<>();
        e.fight.hullDamage(amount, out);
        e.handle(out);
    }

    /** Gets a member up (rescued by someone, on their own, or at the end of the fight). */
    void standUp(Member m, @Nullable Member by) {
        if (m.fallenUntil < 0) {
            return;
        }
        m.fallenUntil = -1;
        m.rescueTicks = 0;
        Player p = Bukkit.getPlayer(m.uuid);
        if (p != null) {
            p.setPose(Pose.STANDING, false);
            freeze(p, false);
            p.clearTitle();
            e.fx.prompts.clear(m.uuid, wiki.creeper.harbor.boss.logic.FxBus.P_FALL);
        }
        if (by != null) {
            by.evasion += 1;
            by.savedCrew++;
            by.activity(e.mgr.now());
            e.broadcast(
                    "boss.down.rescued",
                    Placeholder.unparsed("player", m.name),
                    Placeholder.unparsed("rescuer", by.name));
        } else if (p != null && e.fight.state().fighting()) {
            e.send(m.uuid, "boss.down.up");
        }
        if (m.role == wiki.creeper.harbor.boss.api.BossRole.ANCHOR
                && e.fight.state() != EncounterState.FINAL_TUG
                && e.fight.state().fighting()) {
            m.reopenAt = e.mgr.now() + 10;
        }
    }

    /** Fight over: everyone up. */
    void clear() {
        for (Member m : e.members.values()) {
            standUp(m, null);
        }
    }

    private static void freeze(Player p, boolean on) {
        for (Attribute a : List.of(Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH)) {
            AttributeInstance inst = p.getAttribute(a);
            if (inst == null) {
                continue;
            }
            inst.removeModifier(FREEZE);
            if (on) {
                inst.addModifier(
                        new AttributeModifier(
                                FREEZE, -1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
    }

    /** Removes a leftover freeze (a player who quit while down). */
    static void unfreeze(Player p) {
        freeze(p, false);
        if (p.getPose() == Pose.SWIMMING && !p.isSwimming()) {
            p.setPose(Pose.STANDING, false);
        }
    }

    private static String progress(int value, int max) {
        int n = (int) Math.round(10.0 * value / Math.max(1, max));
        return "■".repeat(Math.clamp(n, 0, 10)) + "□".repeat(Math.clamp(10 - n, 0, 10));
    }
}
