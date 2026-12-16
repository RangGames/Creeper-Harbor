package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.CatfishHunt;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.Geometry;
import wiki.creeper.harbor.boss.logic.PatternScheduler;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.fishing.api.TensionSession;

/**
 * Boss pattern telegraphs: pick a pattern → floor markers → resolution on the ending tick
 * (knockback, debuffs, ship durability, dodges), and the captain's charge dodge input. Main thread
 * only.
 */
final class PatternTelegraphs {

    private static final String HULL_HIT = "harbor:ship.hull_hit";

    private final Encounter e;
    private final PatternScheduler scheduler = new PatternScheduler();
    private final List<Telegraph> telegraphs = new ArrayList<>();

    /** A later shot of a volley ({@code repeat}). */
    private record Pending(BossDef.PatternDef pattern, long at) {}

    private final List<Pending> pending = new ArrayList<>();

    /** Counter-phase HP stages (pool, gap, weak interval, theme). */
    final CounterStages stages;

    PatternTelegraphs(Encounter e) {
        this.e = e;
        this.stages = new CounterStages(e);
    }

    /** Delays the next pattern until after this tick. */
    void delay(long until) {
        scheduler.delay(until);
    }

    /** Shows in-progress markers to a player entering the arena (only if they see tiles). */
    void show(Player p) {
        if (!e.fx.tiles(p)) {
            return;
        }
        for (Telegraph t : telegraphs) {
            t.show(e.mgr.plugin(), p);
        }
    }

    /** Whether an entered counter stage is enraged (shader and HUD flag). */
    boolean enraged() {
        return stages.enraged();
    }

    /** Enters counter stages HP has reached ({@link CounterStages}). */
    void checkStages(long now) {
        stages.check(now);
    }

    /** Telegraphs up now. */
    List<Telegraph> active() {
        return List.copyOf(telegraphs);
    }

    /**
     * Drops every telegraph and queued volley shot without resolving them (the boss was staggered).
     */
    void cancelAll() {
        for (Telegraph t : telegraphs) {
            e.fx.cancelled(t);
            t.remove();
        }
        e.catfish.clear();
        telegraphs.clear();
        pending.clear();
    }

    /** Whether a charge waits for the captain's dodge (steering goes to the dodge then). */
    boolean chargeUp() {
        for (Telegraph t : telegraphs) {
            if (t.chargeSide != null && !t.evaded) {
                return true;
            }
        }
        return false;
    }

    /** Whether a telegraph is up (the HUD holds back role hints so the warning stays visible). */
    boolean telegraphing() {
        return !telegraphs.isEmpty();
    }

    int entityCount() {
        return telegraphs.stream().mapToInt(Telegraph::entityCount).sum();
    }

    void run(long now, BossDef.PhaseKind kind) {
        BossDef.PhaseDef phase = e.def.phase(kind).orElse(null);
        boolean counter = kind == BossDef.PhaseKind.COUNTER;
        if (e.catfish.enabled() && (!counter || telegraphing())) {
            return;
        }
        if (phase == null || (counter && e.stagger.holding(now))) {
            return;
        }
        List<BossDef.PatternDef> candidates = new ArrayList<>();
        for (String pid : counter ? stages.pool() : phase.patterns()) {
            e.def.pattern(pid).ifPresent(candidates::add);
        }
        int gap =
                counter
                        ? stages.gapTicks()
                        : phase.patternGapTicks() > 0
                                ? phase.patternGapTicks()
                                : e.bb.patternGapTicks(e.def.type());
        gap =
                (int)
                        Math.round(
                                gap
                                        * e.affix.gapMult()
                                        * (e.hard ? e.bb.tuning().hardGapMult() : 1));
        // A volley still firing keeps the next pattern back until its last shot is laid
        if (!pending.isEmpty()) {
            return;
        }
        scheduler
                .next(candidates, now, gap, e.random)
                .ifPresent(
                        p -> {
                            start(p, now, true);
                            if (counter && !e.catfish.enabled()) {
                                combo(p, candidates, now);
                            }
                        });
    }

    /**
     * From the first counter stage (from the start in hard mode) a second pattern may land with the
     * first (proposed): the overlap leaves one safe spot, or dodging one walks into the other.
     */
    private void combo(BossDef.PatternDef first, List<BossDef.PatternDef> pool, long now) {
        if ((stages.entered() == 0 && !e.hard)
                || e.random.nextDouble() >= e.bb.tuning().comboChance()
                || telegraphs.isEmpty()) {
            return;
        }
        List<BossDef.PatternDef> others = new ArrayList<>();
        for (BossDef.PatternDef p : pool) {
            if (!p.id().equals(first.id())
                    && !p.charge()
                    && p.repeat() <= 1
                    && p.telegraph().shape() != first.telegraph().shape()) {
                others.add(p);
            }
        }
        if (others.isEmpty()) {
            return;
        }
        BossDef.PatternDef second = others.get(e.random.nextInt(others.size()));
        start(second, now, false);
        e.broadcast("boss.pattern.combo");
    }

    /**
     * Lays one telegraph of a pattern.
     *
     * @param first the pattern's first shot: plays the animation, warns, and queues the rest of a
     *     volley
     */
    private void start(BossDef.PatternDef pattern, long now, boolean first) {
        var def = e.def;
        var bb = e.bb;
        var random = e.random;
        List<Member> present = new ArrayList<>();
        for (Member m : e.members.values()) {
            if (m.present() && Bukkit.getPlayer(m.uuid) != null) {
                present.add(m);
            }
        }
        Location spawn = e.deckSpawn();
        // Where the boss is now (it swims around), not its arena point
        Location boss = e.bossRig.location();
        double ox;
        double oz;
        // Deck surface: the spawn is the feet position on the platform, so tiles at floorY sit on
        // top of the deck blocks (one block lower, they were drawn inside them and never seen)
        double floorY = spawn.getY();
        double dirX = spawn.getX() - boss.getX();
        double dirZ = spawn.getZ() - boss.getZ();
        switch (pattern.telegraph().at()) {
            case MEMBER -> {
                Location lure = first ? e.roles.takeLure(now) : null;
                if (lure != null) {
                    ox = lure.getX();
                    oz = lure.getZ();
                } else if (present.isEmpty()) {
                    ox = spawn.getX();
                    oz = spawn.getZ();
                } else {
                    // Prefer members who can move: anchors on a line are frozen in place and
                    // could never dodge (proposed)
                    List<Member> free = present.stream().filter(m -> m.session == null).toList();
                    List<Member> pool = free.isEmpty() ? present : free;
                    Player target = Bukkit.getPlayer(pool.get(random.nextInt(pool.size())).uuid);
                    Location tl = target == null ? spawn : BossItems.loc(target);
                    ox = tl.getX();
                    oz = tl.getZ();
                    if (def.isWorld()) {
                        floorY = tl.getY();
                    }
                }
            }
            case DECK -> {
                ox = spawn.getX();
                oz = spawn.getZ();
            }
            case BOSS -> {
                ox = boss.getX();
                oz = boss.getZ();
                if (def.isWorld() && !present.isEmpty()) {
                    Player target =
                            Bukkit.getPlayer(present.get(random.nextInt(present.size())).uuid);
                    if (target != null) {
                        dirX = target.getX() - ox;
                        dirZ = target.getZ() - oz;
                        floorY = target.getY();
                    }
                }
            }
            default -> throw new IllegalStateException();
        }
        int ticks =
                pattern.telegraph().ticks() > 0
                        ? pattern.telegraph().ticks()
                        : bb.telegraphTicks(def.type());
        ticks =
                (int)
                        Math.round(
                                ticks
                                        * e.affix.telegraphMult()
                                        * (e.hard ? bb.tuning().hardTelegraphMult() : 1));
        if (e.latencySlow) {
            ticks += bb.latencyExtraTicks();
        }
        if (e.catfish.enabled()) {
            ticks = CatfishHunt.windup(ticks, stages.enraged());
        }
        Geometry.Area area = Geometry.Area.of(pattern.telegraph(), ox, oz, dirX, dirZ);
        Qte.Key side = null;
        if (pattern.charge()) {
            side = random.nextBoolean() ? Qte.Key.LEFT : Qte.Key.RIGHT;
        }
        Telegraph t = new Telegraph(pattern, area, now, now + ticks, floorY, e.world, side);
        // While enraged a pattern may be a feint (proposed): the boss winds up and pulls back
        t.feint =
                first
                        && side == null
                        && stages.enraged()
                        && pattern.counter() == null
                        && random.nextDouble() < bb.tuning().feintChance();
        List<Player> tileViewers = new ArrayList<>();
        List<Player> hidden = new ArrayList<>();
        for (Player p : e.viewers()) {
            (e.fx.tiles(p) ? tileViewers : hidden).add(p);
        }
        t.spawn(
                e.mgr.plugin(),
                def.isWorld() ? null : tileViewers,
                def.isWorld() ? hidden : List.of(),
                (float) (def.isWorld() ? bb.worldRadius() / 64.0 : 1.0));
        e.fx.telegraph(t);
        for (Member m : present) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null && t.contains(BossItems.loc(p))) {
                t.insideAtStart.add(m.uuid);
            }
        }
        telegraphs.add(t);
        e.mechanic.patternStarted(pattern, t, now);
        if (!first) {
            return;
        }
        e.stagger.patternStarted(pattern);
        if (e.catfish.enabled()) {
            e.catfish.prepare(t);
        }
        for (int i = 1; i < pattern.repeat(); i++) {
            pending.add(new Pending(pattern, now + (long) i * pattern.repeatIntervalTicks()));
        }
        RigInstance r = e.bossRig.instance();
        String anim = pattern.animation();
        if (r != null && anim != null) {
            r.playOnce(anim, null);
        }
        Component name = MiniMessage.miniMessage().deserialize(pattern.name());
        Component warn = e.stagger.warn(pattern, name);
        UUID helm = e.stations.helm();
        for (Member m : present) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null) {
                continue;
            }
            if (e.catfish.enabled() && (side == null || !m.uuid.equals(helm))) {
                continue;
            }
            if (side != null
                    && m.uuid.equals(helm)
                    && e.fx.prompts.show(p, FxBus.P_DODGE, keyArg(side.inverted()), ticks)) {
                continue;
            }
            if (m.session != null
                    && !(side != null && m.uuid.equals(helm))
                    && e.fx.prompts.show(
                            p, FxBus.P_WARN, e.stagger.counterable(pattern) ? 1 : 0, ticks)) {
                continue;
            }
            if (side != null && m.uuid.equals(helm)) {
                e.mgr.api()
                        .ui()
                        .title(
                                p,
                                e.msg("boss.charge.title"),
                                EncounterHud.subtitle(e.msg("boss.charge." + side.key())),
                                Duration.ZERO,
                                Duration.ofMillis(ticks * 50L),
                                Duration.ofMillis(100));
            } else if (m.session != null) {
                // The anchor gauge redraws the action bar every 2 ticks, so a warning there would
                // never be seen: use the subtitle for the telegraph time instead
                e.mgr.api()
                        .ui()
                        .title(
                                p,
                                Component.empty(),
                                EncounterHud.subtitle(warn),
                                Duration.ZERO,
                                Duration.ofMillis(ticks * 50L),
                                Duration.ofMillis(100));
            } else {
                e.mgr.api().ui().actionBar(p, warn);
            }
        }
    }

    void update(long now) {
        for (var it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (now >= p.at()) {
                it.remove();
                start(p.pattern(), now, false);
            }
        }
        List<Player> viewers = e.viewers();
        // A copy: resolving can end the encounter, which clears the list (clear()), or start
        // another telegraph
        for (Telegraph t : List.copyOf(telegraphs)) {
            // A stagger cancels the others mid-loop
            if (!telegraphs.contains(t)) {
                continue;
            }
            e.stagger.sample(t);
            if (now >= t.end) {
                telegraphs.remove(t);
                if (e.stagger.countered(t, now)) {
                    e.fx.cancelled(t);
                } else {
                    resolve(t, now);
                    e.fx.resolved(t);
                }
                t.remove();
                if (e.finished()) {
                    return;
                }
            } else if ((now - t.start) % 2 == 0) {
                t.particles(now, viewers);
            }
        }
        // Groggy: it stops swimming and faces the deck like during a telegraph
        if (e.catfish.enabled()) {
            e.catfish.tick(now);
        } else {
            e.bossRig.tickMove(now, !telegraphs.isEmpty() || e.stagger.groggy());
        }
    }

    /**
     * Resolution on the tick a telegraph ends: knockback, debuffs, ship durability, telegraph area
     * dodges, captain dodge.
     */
    private void resolve(Telegraph t, long now) {
        BossDef.Effect effect = t.pattern.effect();
        if (t.feint) {
            e.fx.cancelled(t);
            e.broadcast("boss.pattern.feint");
            for (Member m : e.members.values()) {
                if (t.insideAtStart.contains(m.uuid)) {
                    m.evasion += 0.5;
                }
            }
            return;
        }
        boolean anyInside = false;
        boolean evaded = t.chargeSide != null && t.evaded;
        double core = e.bb.tuning().downCore();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present() || m.fallen(now)) {
                continue;
            }
            Location loc = BossItems.loc(p);
            boolean inside = t.contains(loc);
            if (!inside) {
                if (t.insideAtStart.contains(m.uuid)) {
                    m.evasion += 1;
                    m.activity(now);
                    e.worldBoss.activity(m.uuid, now);
                }
                continue;
            }
            anyInside = true;
            if (evaded) {
                continue;
            }
            e.fx.playerHit(
                    m.uuid,
                    m.session == null && t.pattern.fx().impact() == BossDef.ImpactStyle.MUD);
            if (m.session != null) {
                // Anchor holding a line cannot move: the hit still damages the ship, but no
                // knockback (it would push them into the water) or debuff (proposed)
                continue;
            }
            // The core of a big hit knocks down (proposed); the edge only pushes
            if (effect.hullDamage() > 0
                    && !e.def.isWorld()
                    && t.area.core(loc.getX(), loc.getZ(), core)
                    && e.downs.knockDown(m, p)) {
                continue;
            }
            if (effect.knockback() > 0) {
                Vector push = new Vector(loc.getX() - t.area.ox(), 0, loc.getZ() - t.area.oz());
                if (push.lengthSquared() < 1e-4) {
                    push = new Vector(e.random.nextDouble(-1, 1), 0, e.random.nextDouble(-1, 1));
                }
                push.normalize().multiply(effect.knockback() * e.affix.knockbackMult()).setY(0.35);
                Entity vehicle = p.getVehicle();
                if (vehicle != null) {
                    // A passenger ignores velocity: shove the boat they ride instead
                    vehicle.setVelocity(push.setY(Math.min(push.getY(), 0.1)));
                } else {
                    p.setVelocity(push);
                }
            }
            applyDebuff(m, p, effect, now);
        }
        if (effect.tension() != 0 && !evaded) {
            for (Member m : e.members.values()) {
                TensionSession s = m.session;
                // A lowered (paused) line is not pulled: the jolt would pile up while paused and
                // snap the line the moment the rod is raised again
                if (s != null && s.isActive() && !s.paused()) {
                    s.addTension(effect.tension());
                }
            }
        }
        if (t.chargeSide != null && evaded) {
            UUID h = e.stations.helm();
            Member captain = h == null ? null : e.members.get(h);
            if (captain != null) {
                captain.evasion += 1;
                captain.activity(now);
            }
            e.broadcast("boss.charge.evaded");
            e.combat.addPosture(e.bb.tuning().postureDodge(), now);
            exposeAfter(t, now);
            e.mechanic.patternLanded(t, now);
            return;
        }
        Location spawn = e.deckSpawn();
        boolean shipHit =
                anyInside || (!e.def.isWorld() && t.area.contains(spawn.getX(), spawn.getZ()));
        if (shipHit && effect.hullDamage() > 0) {
            var fight = e.fight;
            List<Fight.Transition> out = new ArrayList<>();
            int lost = fight.hullDamage(effect.hullDamage(), out);
            if (lost > 0) {
                e.fx.shake(Math.min(1.0, 0.25 + lost / 20.0));
                e.stations.damageRepairPoint();
                HarborSounds.playAt(
                        spawn, HULL_HIT, HarborSounds.Options.DEFAULT, e.onlinePlayers());
                e.hud.broadcastBar(
                        "boss.hull.hit",
                        Placeholder.unparsed("lost", String.valueOf(lost)),
                        Placeholder.unparsed("hull", String.valueOf(fight.hull())),
                        Placeholder.unparsed("max", String.valueOf(fight.hullMax())));
            }
            e.handle(out);
        }
        exposeAfter(t, now);
        if (!e.finished()) {
            e.mechanic.patternLanded(t, now);
        }
    }

    /** Opens the weak point after a pattern with expose_weak (counter only). */
    private void exposeAfter(Telegraph t, long now) {
        int ticks = t.pattern.exposeWeakTicks();
        if (ticks > 0 && !e.finished() && e.fight.state() == EncounterState.COUNTER) {
            e.combat.exposeWeak(now, ticks);
        }
    }

    private void applyDebuff(Member m, Player p, BossDef.Effect effect, long now) {
        int ticks = Math.max(20, effect.debuffTicks());
        PotionEffectType type =
                switch (effect.debuff()) {
                    case NONE -> null;
                    case BLIND -> PotionEffectType.BLINDNESS;
                    case DARKNESS -> PotionEffectType.DARKNESS;
                    case SLOW -> PotionEffectType.SLOWNESS;
                    case LEVITATE -> PotionEffectType.LEVITATION;
                    case INVERT -> PotionEffectType.NAUSEA;
                };
        if (type == null) {
            return;
        }
        p.addPotionEffect(new PotionEffect(type, ticks, 0, false, false, true));
        if (effect.debuff() == BossDef.Debuff.INVERT) {
            m.invertedUntil = now + ticks;
        }
        e.mgr.api().ui().actionBar(p, e.msg("boss.debuff." + effect.debuff().key()));
    }

    void clear() {
        for (Telegraph t : telegraphs) {
            t.remove();
        }
        e.catfish.clear();
        telegraphs.clear();
        pending.clear();
        e.stagger.clear();
    }

    /** Prompt argument of a side key: 1 A (left), 2 D (right). */
    static int keyArg(Qte.Key key) {
        return key == Qte.Key.LEFT ? 1 : 2;
    }

    /**
     * Input from the captain at the helm: pressing opposite to the charge dodges it (within 4
     * blocks of the helm).
     */
    void steer(Player p, Member m, Set<Qte.Key> pressed) {
        for (Telegraph t : telegraphs) {
            Qte.Key side = t.chargeSide;
            if (side == null || t.evaded) {
                continue;
            }
            Interaction w = e.stations.wheel();
            if (w != null && BossItems.loc(w).distanceSquared(BossItems.loc(p)) > 16) {
                e.send(m.uuid, "boss.wheel.too_far");
                continue;
            }
            Qte.Key opposite = side.inverted();
            if (pressed.contains(opposite) || (e.affix.easyDodge() && pressed.contains(side))) {
                t.evaded = true;
                e.fx.prompts.judge(m.uuid, FxBus.P_DODGE, true);
                e.mgr.api().ui().actionBar(p, e.msg("boss.charge.ok"));
            } else if (pressed.contains(side)) {
                e.fx.prompts.judge(m.uuid, FxBus.P_DODGE, false);
                e.mgr.api().ui().actionBar(p, e.msg("boss.charge.wrong"));
            }
        }
    }
}
