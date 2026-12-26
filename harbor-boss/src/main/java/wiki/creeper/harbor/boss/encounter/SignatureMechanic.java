package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.content.BossMechanic;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.common.rig.Vec3;

/**
 * The boss's signature mechanic (proposed, bosses/*.yml {@code mechanic}): mud that piles up and
 * walls off the deck, a boss hiding in one of several holes, an ice floor that breaks, a deck that
 * tilts or turns, heat that builds up away from shade, a gravity zone that floats players to the
 * boss's back, and lightning rods that turn bolts on the boss. Blocks changed here go back with the
 * arena ({@link TempDecks#edit}). Main thread only.
 */
final class SignatureMechanic {

    private final Encounter e;

    /** Mud and broken ice (the blocks this mechanic changes). */
    final MechanicFloor floor;

    // HIDE
    private int hole = -1;
    private long hideUntil = -1;
    private long nextHide = -1;

    // HEAT
    private final Map<UUID, Double> heat = new HashMap<>();

    // GRAVITY
    private @Nullable Location zone;
    private long zoneUntil = -1;
    private long nextZone = -1;

    // RODS
    private final List<BlockDisplay> rods = new ArrayList<>();
    private int strikeRod = -1;
    private long strikeAt = -1;
    private long nextStrike = -1;

    SignatureMechanic(Encounter e) {
        this.e = e;
        this.floor = new MechanicFloor(e, this);
    }

    /**
     * The boss's mechanic. Read when needed, not in the constructor: Encounter builds this as a
     * field before its constructor sets {@code def}.
     */
    private @Nullable BossMechanic def() {
        return e.def.mechanic();
    }

    BossMechanic.@Nullable Kind kind() {
        BossMechanic d = def();
        return d == null ? null : d.kind();
    }

    double power(double fallback) {
        BossMechanic d = def();
        double p = d == null || d.power() <= 0 ? fallback : d.power();
        return e.hard ? p * e.bb.tuning().hardMechanicMult() : p;
    }

    private int window(int fallback) {
        BossMechanic d = def();
        return d == null || d.windowTicks() <= 0 ? fallback : d.windowTicks();
    }

    private int interval(int fallback) {
        BossMechanic d = def();
        int i = d == null || d.intervalTicks() <= 0 ? fallback : d.intervalTicks();
        return e.hard ? (int) Math.round(i / e.bb.tuning().hardMechanicMult()) : i;
    }

    private List<Location> points() {
        List<Location> out = new ArrayList<>();
        BossMechanic d = def();
        if (d != null) {
            for (Vec3 v : d.points()) {
                Location at = e.deck(v);
                out.add(e.ship.active() ? e.ship.carried(at) : at);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Lifecycle

    /** The boss is hooked: the mechanic starts (rods go up, timers begin). */
    void start(long now) {
        BossMechanic.Kind k = kind();
        if (k == null) {
            return;
        }
        nextHide = now + interval(360);
        nextZone = now + interval(400);
        nextStrike = now + interval(300);
        if (k == BossMechanic.Kind.RODS) {
            for (Location at : points()) {
                BlockDisplay rod =
                        e.world.spawn(
                                at,
                                BlockDisplay.class,
                                d -> {
                                    d.setPersistent(false);
                                    d.setBlock(Material.LIGHTNING_ROD.createBlockData());
                                    d.setTransformation(
                                            new Transformation(
                                                    new Vector3f(-0.75f, 0, -0.75f),
                                                    new AxisAngle4f(),
                                                    new Vector3f(1.5f, 3.5f, 1.5f),
                                                    new AxisAngle4f()));
                                    d.setGlowing(false);
                                });
                rods.add(rod);
            }
        }
    }

    /** Fight over: every changed block back, displays and effects gone. */
    void clear() {
        floor.clear();
        for (BlockDisplay rod : rods) {
            rod.remove();
        }
        rods.clear();
        heat.clear();
        zone = null;
        hole = -1;
    }

    // ------------------------------------------------------------------ Pattern hooks

    void patternStarted(BossDef.PatternDef pattern, Telegraph t, long now) {
        BossMechanic d = def();
        if (d == null || !d.triggeredBy(pattern.id())) {
            return;
        }
        switch (d.kind()) {
            case TILT -> {
                double deg = power(10) * (e.random.nextBoolean() ? 1 : -1);
                e.ship.tilt(deg, window((int) (t.end - t.start) + 60));
                e.broadcast(
                        "boss.mechanic.tilt", Placeholder.unparsed("side", deg > 0 ? "오른쪽" : "왼쪽"));
            }
            case SPIN -> {
                double deg = power(45) * (e.random.nextBoolean() ? 1 : -1);
                e.ship.turn(deg, window(80));
                e.broadcast("boss.mechanic.spin");
            }
            default -> {
                // Others react when the pattern lands
            }
        }
    }

    void patternLanded(Telegraph t, long now) {
        BossMechanic d = def();
        if (d == null || !d.triggeredBy(t.pattern.id()) || e.ship.active()) {
            return;
        }
        switch (d.kind()) {
            case MUD -> floor.mudAt(t);
            case ICE -> floor.breakIce(t);
            default -> {
                // Others are driven elsewhere
            }
        }
    }

    /** Right-click on mud (or with a repair kit near broken ice). True if consumed. */
    boolean click(Player p, @Nullable Block block, @Nullable ItemStack hand) {
        Member member = e.members.get(p.getUniqueId());
        return member != null
                && member.canAct(e.mgr.now())
                && e.inArena(BossItems.loc(p))
                && floor.click(p, block, hand);
    }

    // ------------------------------------------------------------------ Steering (TILT)

    /** The captain steers against a tilt to take part of it out. */
    void steer(Player p, Member m, Set<Qte.Key> pressed) {
        if (kind() != BossMechanic.Kind.TILT || !e.ship.tilting()) {
            return;
        }
        int side = e.ship.tiltSide();
        Qte.Key against = side > 0 ? Qte.Key.LEFT : Qte.Key.RIGHT;
        if (pressed.contains(against)) {
            e.ship.counterTilt(e.bb.tuning().deckCaptainCounter());
            m.evasion += 0.5;
            m.activity(e.mgr.now());
            e.broadcast("boss.mechanic.tilt_held", Placeholder.unparsed("player", m.name));
        }
    }

    // ------------------------------------------------------------------ Tick

    void tick(long now) {
        BossMechanic.Kind k = kind();
        EncounterState s = e.fight.state();
        if (k == null || (s != EncounterState.COUNTER && s != EncounterState.HOOK)) {
            return;
        }
        switch (k) {
            case MUD -> floor.tickMud(now);
            case HIDE -> tickHide(now);
            case HEAT -> tickHeat(now);
            case GRAVITY -> tickGravity(now);
            case RODS -> tickRods(now);
            default -> {
                // Driven by patterns
            }
        }
    }

    private void tickHide(long now) {
        if (e.fight.state() != EncounterState.COUNTER) {
            return;
        }
        List<Location> holes = points();
        if (holes.size() < 2) {
            return;
        }
        if (hole < 0) {
            if (now < nextHide || e.stagger.groggy() || e.combat.weakExposed()) {
                return;
            }
            hole = e.random.nextInt(holes.size());
            hideUntil = now + window(120);
            e.patterns.cancelAll();
            e.patterns.delay(hideUntil + 20);
            e.bossRig.hide(true);
            e.broadcast("boss.mechanic.hide", Placeholder.component("boss", e.bossName()));
            return;
        }
        // Clues: bubbles everywhere, a real column and a low rumble at the right hole
        if (now % 4 == 0) {
            for (int i = 0; i < holes.size(); i++) {
                Location at = holes.get(i);
                e.world.spawnParticle(
                        Particle.BUBBLE_POP, at, i == hole ? 10 : 3, 0.4, 0.1, 0.4, 0.02);
                if (i == hole) {
                    e.world.spawnParticle(
                            Particle.BUBBLE_COLUMN_UP, at, 6, 0.3, 0.2, 0.3, 0.05, 1.0f);
                }
            }
        }
        if (now % 30 == 0) {
            e.world.playSound(
                    holes.get(hole), Sound.BLOCK_BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, 1.2f, 0.7f);
        }
        if (now >= hideUntil) {
            // Missed: it bursts out at the deck
            Location out = holes.get(hole);
            endHide(now);
            e.fx.feedback.bigImpact(out, 0.9);
            e.broadcast("boss.mechanic.ambush", Placeholder.component("boss", e.bossName()));
            List<Fight.Transition> tr = new ArrayList<>();
            e.fight.hullDamage((int) Math.round(power(15)), tr);
            for (Player p : e.onlinePlayers()) {
                Member m = e.members.get(p.getUniqueId());
                if (m != null
                        && m.canAct(now)
                        && p.getWorld().equals(out.getWorld())
                        && BossItems.loc(p).distanceSquared(out) <= 16) {
                    e.downs.knockDown(m, p);
                }
            }
            e.handle(tr);
        }
    }

    void surfaceForTug(long now) {
        if (hole >= 0) endHide(now);
    }

    private void endHide(long now) {
        hole = -1;
        hideUntil = -1;
        nextHide = now + interval(360);
        e.bossRig.hide(false);
    }

    /** A harpoon flying past this spot: into the right hole drags the boss out. */
    boolean harpoonAt(Player thrower, Location from, Location at) {
        if (hole < 0 || kind() != BossMechanic.Kind.HIDE) return false;
        long now = e.mgr.now();
        Member m = e.members.get(thrower.getUniqueId());
        if (m == null || !m.canAct(now)) return false;
        List<Location> holes = points();
        int first = -1;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < holes.size(); i++) {
            Location h = holes.get(i);
            if (!h.getWorld().equals(at.getWorld())) continue;
            double t =
                    wiki.creeper.harbor.boss.logic.Geometry.sphereHit(
                            from.getX() - h.getX(),
                            from.getY() - h.getY(),
                            from.getZ() - h.getZ(),
                            at.getX() - h.getX(),
                            at.getY() - h.getY(),
                            at.getZ() - h.getZ(),
                            2.6);
            if (t >= 0 && t < best) {
                first = i;
                best = t;
            }
        }
        if (first >= 0) {
            Location h = holes.get(first);
            if (first == hole) {
                endHide(now);
                e.fx.feedback.bigImpact(h, 0.8);
                BossMechanic d = def();
                int groggy = d == null || d.groggyTicks() <= 0 ? 80 : d.groggyTicks();
                e.stagger.mechanicGroggy(now, groggy, "boss.mechanic.dragged_out", m);
            } else {
                e.world.spawnParticle(Particle.SPLASH, h, 20, 0.4, 0.2, 0.4, 0.1);
                e.send(thrower.getUniqueId(), "boss.mechanic.wrong_hole");
            }
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ HEAT

    private void tickHeat(long now) {
        if (now % 20 != 0) {
            return;
        }
        var t = e.bb.tuning();
        List<Location> shade = points();
        double rise = power(4) / 100.0;
        Location boss = e.bossRig.location();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null
                    || !m.canAct(now)
                    || e.camera.watching(m.uuid)
                    || !p.getWorld().equals(boss.getWorld())) {
                continue;
            }
            Location at = BossItems.loc(p);
            boolean shaded = false;
            for (Location s : shade) {
                if (s.getWorld().equals(at.getWorld()) && s.distanceSquared(at) <= 6.25) {
                    shaded = true;
                    break;
                }
            }
            double near = at.distanceSquared(boss) < 64 ? 1.5 : 1.0;
            double h = heat.getOrDefault(m.uuid, 0.0);
            h = shaded ? h - t.heatShadeCool() : h + rise * near;
            h = Math.clamp(h, 0, 1);
            if (h >= 1) {
                e.downs.knockDown(m, p);
                h = 0.4;
            }
            heat.put(m.uuid, h);
            if (h >= 0.5) {
                int n = (int) Math.round(h * 10);
                e.mgr.api()
                        .ui()
                        .actionBar(
                                p,
                                e.msg(
                                        "boss.mechanic.heat",
                                        Placeholder.unparsed(
                                                "bar", "■".repeat(n) + "□".repeat(10 - n))));
                p.getWorld()
                        .spawnParticle(
                                Particle.FLAME, at.clone().add(0, 1, 0), 3, 0.3, 0.5, 0.3, 0.01);
            }
        }
    }

    /** The quartermaster ate: everyone near them cools down. */
    void fed(Location at) {
        if (kind() != BossMechanic.Kind.HEAT) {
            return;
        }
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null
                    && m.present()
                    && p.getWorld().equals(at.getWorld())
                    && BossItems.loc(p).distanceSquared(at) <= 64) {
                heat.computeIfPresent(
                        m.uuid, (k, v) -> Math.max(0, v - e.bb.tuning().heatFoodCool()));
            }
        }
        e.broadcast("boss.mechanic.cooled");
    }

    // ------------------------------------------------------------------ GRAVITY

    private void tickGravity(long now) {
        if (e.fight.state() != EncounterState.COUNTER) {
            return;
        }
        Location z = zone;
        if (z == null) {
            if (now < nextZone) {
                return;
            }
            List<Player> on =
                    e.onlinePlayers().stream()
                            .filter(p -> e.inArena(BossItems.loc(p)))
                            .filter(
                                    p ->
                                            e.member(p.getUniqueId())
                                                    .filter(m -> m.canAct(now))
                                                    .isPresent())
                            .toList();
            if (on.isEmpty()) {
                return;
            }
            Location at = BossItems.loc(on.get(e.random.nextInt(on.size())));
            zone = at;
            zoneUntil = now + window(160);
            e.broadcast("boss.mechanic.gravity");
            return;
        }
        double r = power(4);
        if (now % 3 == 0) {
            for (int i = 0; i < 12; i++) {
                double a = (now / 3.0 + i) * Math.PI / 6;
                e.world.spawnParticle(
                        Particle.REVERSE_PORTAL,
                        z.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r),
                        1,
                        0,
                        0,
                        0,
                        0);
            }
        }
        for (Player p : e.onlinePlayers()) {
            if (inZone(p)) {
                p.addPotionEffect(
                        new PotionEffect(PotionEffectType.LEVITATION, 15, 0, false, false, true));
            }
        }
        if (now >= zoneUntil) {
            zone = null;
            nextZone = now + interval(400);
        }
    }

    private boolean inZone(Player p) {
        Location z = zone;
        if (z == null || !z.getWorld().equals(p.getWorld())) {
            return false;
        }
        Location at = BossItems.loc(p);
        double r = power(4);
        double dx = at.getX() - z.getX();
        double dz = at.getZ() - z.getZ();
        return dx * dx + dz * dz <= r * r;
    }

    /** A member floating in the gravity zone reaches the boss's back: any part counts as weak. */
    boolean weakReach(Member m) {
        if (kind() != BossMechanic.Kind.GRAVITY) {
            return false;
        }
        Player p = Bukkit.getPlayer(m.uuid);
        return p != null && inZone(p) && !BossItems.loc(p).subtract(0, 0.2, 0).getBlock().isSolid();
    }

    // ------------------------------------------------------------------ RODS

    private void tickRods(long now) {
        if (rods.isEmpty() || e.fight.state() != EncounterState.COUNTER) {
            return;
        }
        if (strikeRod < 0) {
            if (now < nextStrike) {
                return;
            }
            strikeRod = e.random.nextInt(rods.size());
            strikeAt = now + window(60);
            BlockDisplay rod = rods.get(strikeRod);
            rod.setGlowing(true);
            e.broadcast("boss.mechanic.rod_charge");
            return;
        }
        BlockDisplay rod = rods.get(strikeRod);
        Location at = rod.getLocation();
        if (now % 4 == 0) {
            e.world.spawnParticle(
                    Particle.ELECTRIC_SPARK, at.clone().add(0, 3, 0), 8, 0.3, 0.5, 0.3, 0.1);
        }
        if (now < strikeAt) {
            return;
        }
        rod.setGlowing(false);
        strikeRod = -1;
        nextStrike = now + interval(300);
        e.world.strikeLightningEffect(at);
        Member guard = null;
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null
                    && m.canAct(now)
                    && p.getWorld().equals(at.getWorld())
                    && BossItems.loc(p).distanceSquared(at) <= 6.25) {
                guard = m;
                break;
            }
        }
        if (guard == null) {
            e.broadcast("boss.mechanic.rod_missed");
            return;
        }
        Location boss = e.bossRig.location();
        e.world.strikeLightningEffect(boss);
        List<Fight.Transition> tr = new ArrayList<>();
        double dealt = e.fight.damage(e.fight.maxHp() * power(2) / 100.0, tr);
        guard.damage += dealt;
        guard.activity(now);
        e.worldBoss.activity(guard.uuid, now);
        e.fx.feedback.bigImpact(boss, 0.7);
        e.broadcast(
                "boss.mechanic.rod_hit",
                Placeholder.unparsed("player", guard.name),
                Placeholder.unparsed("damage", String.valueOf(Math.round(dealt))));
        e.handle(tr);
    }

    int entityCount() {
        return rods.size();
    }
}
