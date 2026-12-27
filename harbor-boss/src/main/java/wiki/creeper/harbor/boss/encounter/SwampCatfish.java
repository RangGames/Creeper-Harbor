package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.RaftHunt;
import wiki.creeper.harbor.boss.logic.RaftHunt.Move;
import wiki.creeper.harbor.boss.logic.RaftHunt.Step;

/** Free-role raft hunt. The shared fight still owns time, hull, HP, presence and rewards. */
final class SwampCatfish {
    private final Encounter e;
    private final RaftStations stations;
    final RaftCrewHud crewHud;
    private final RaftEffects effects;
    private @Nullable RaftHunt hunt;
    private long repairedAt = -1000;
    private final java.util.Map<UUID, Location> last = new java.util.HashMap<>();
    private final java.util.Map<UUID, Long> clicks = new java.util.HashMap<>();
    private final java.util.List<Pool> pools = new ArrayList<>();
    private final java.util.ArrayDeque<Location> trail = new java.util.ArrayDeque<>();

    private record Pool(Location at, long lands) {}

    private long missingSince = -1;

    SwampCatfish(Encounter e) {
        this.e = e;
        stations = new RaftStations(e);
        crewHud = new RaftCrewHud(e);
        effects = new RaftEffects(e);
    }

    boolean enabled() {
        return RaftSea.matches(e.def);
    }

    void spawn() {
        stations.spawn();
    }

    void show(Player p) {
        stations.show(p);
    }

    void remove() {
        crewHud.clear();
        stations.remove();
    }

    private RaftHunt state() {
        if (hunt == null) {
            var b = e.bb.balance();
            hunt =
                    new RaftHunt(
                            e.random,
                            e.hard,
                            new RaftHunt.Timing(
                                    Math.clamp(b.integer("boss.raft.warning_ticks", 76), 54, 100),
                                    Math.clamp(b.integer("boss.raft.phase_cut_ticks", 7), 0, 15),
                                    Math.clamp(b.integer("boss.raft.link_ticks", 30), 10, 60)));
        }
        return hunt;
    }

    void begin() {
        state().begin(e.mgr.now());
        e.broadcast("raft.guide");
        e.broadcast(e.onlinePlayers().size() > 1 ? "raft.team" : "raft.solo");
        effects.animate("emerge");
        e.ship.jolt(.1);
    }

    void net() {
        state().tug(e.mgr.now());
        pools.clear();
        e.hud.titleAll("raft.net_title", "raft.net_hint");
        e.broadcast("raft.net_hint");
        e.bossRig.roar();
        effects.splash();
        stations.update(state(), e.mgr.now(), false);
    }

    boolean closing() {
        return hunt != null && hunt.closing();
    }

    int metres() {
        return hunt == null ? 0 : hunt.metres();
    }

    double bar() {
        return e.fight.state() == EncounterState.FINAL_TUG ? metres() / 18.0 : e.fight.hpRatio();
    }

    double progress() {
        return hunt == null
                ? 0
                : switch (hunt.step()) {
                    case WARN, IMPACT -> hunt.braced() ? 1 : hunt.progress(e.mgr.now());
                    case OPEN, REEL -> 1 - hunt.progress(e.mgr.now());
                    default -> 0;
                };
    }

    private boolean repairReady(long now) {
        return now - repairedAt >= e.bb.balance().integer("boss.raft.repair_ticks", 500);
    }

    private boolean active(Player p, Member m, long now) {
        return m.present()
                && !m.fallen(now)
                && !e.camera.watching(m.uuid)
                && e.inArena(BossItems.loc(p))
                && BossItems.loc(p).getY() >= e.deckSpawn().getY() - .5
                && (e.fight.state() == EncounterState.COUNTER
                        || e.fight.state() == EncounterState.FINAL_TUG)
                && !closing();
    }

    void click(Player p, int index) {
        long now = e.mgr.now();
        UUID id = p.getUniqueId();
        Member m = e.members.get(id);
        if (m == null
                || !active(p, m, now)
                || !stations.near(p, index)
                || now - clicks.getOrDefault(id, -100L) < 5) return;
        clicks.put(id, now);
        RaftHunt h = state();
        if (index == 0) {
            if (!h.reel(now)) return;
            effects.splash();
            e.ship.jolt(.1);
            e.fx.shake(.32);
            m.tensionTicks += 20;
            if (h.closing()) {
                crewHud.clear();
                e.downs.clear();
                e.camera.shot(BossCamera.Shot.FINISH);
                effects.animate("emerge");
                e.bossRig.roar();
                e.broadcast("raft.closing");
            } else
                e.broadcast(
                        "raft.reeled", Placeholder.unparsed("metres", String.valueOf(h.metres())));
        } else if (index == 3) {
            if (h.metres() > 0 || !repairReady(now)) return;
            int n = e.fight.repair(e.bb.balance().integer("boss.raft.repair_amount", 16));
            if (n == 0) {
                e.send(id, "raft.full");
                return;
            }
            repairedAt = now;
            m.repair += n;
            m.repairsMade++;
            e.broadcast("raft.repaired", Placeholder.unparsed("amount", String.valueOf(n)));
        } else {
            if (!h.lure(index == 1 ? -1 : 1)) return;
            e.broadcast(
                    index == 1 ? "raft.lure_left" : "raft.lure_right",
                    Placeholder.unparsed("uses", String.valueOf(h.lures())));
        }
        m.activity(now);
        p.playSound(BossItems.loc(p), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.35f);
        stations.update(h, now, repairReady(now));
    }

    boolean interact(Player p, org.bukkit.block.@Nullable Block block) {
        long now = e.mgr.now();
        Member m = e.members.get(p.getUniqueId());
        if (m == null || !active(p, m, now)) return false;
        if (block != null) {
            var at = block.getLocation().add(.5, 1, .5);
            for (var pool : pools) {
                if (now >= pool.lands()
                        && pool.at().distanceSquared(at) < 4
                        && BossItems.loc(p).distanceSquared(at) < 30) {
                    pools.remove(pool);
                    m.poolsCleared++;
                    m.evasion++;
                    m.activity(now);
                    effects.clean(at);
                    return true;
                }
            }
        }
        RaftHunt h = state();
        if (h.step() != Step.OPEN) return false;
        if (h.hit(m.uuid)) return true;
        var eye = BossItems.eye(p);
        if (trail.stream()
                .noneMatch(
                        t ->
                                eye.getDirection()
                                                .dot(
                                                        t.toVector()
                                                                .subtract(eye.toVector())
                                                                .normalize())
                                        > .79)) {
            if (now - clicks.getOrDefault(m.uuid, -100L) > 12) {
                e.send(m.uuid, "raft.aim");
                clicks.put(m.uuid, now);
            }
            return true;
        }
        int points = h.strike(m.uuid, now);
        if (points > 0) {
            m.activity(now);
            e.counters++;
            m.countersLanded++;
            effects.strike(eye);
            if (h.braced() && !h.first()) {
                if (h.linked()) {
                    e.broadcast("raft.linked");
                    for (Player ally : e.onlinePlayers()) {
                        var member = e.members.get(ally.getUniqueId());
                        if (member != null && h.landed(member.uuid) && active(ally, member, now)) {
                            heal(ally, 2);
                            ally.playSound(
                                    BossItems.loc(ally), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.8f);
                        }
                    }
                } else if (h.rings().size() == 1) heal(p, 1);
            }
            damage(points, java.util.List.of(m));
        }
        return true;
    }

    private void damage(int points, java.util.List<Member> crew) {
        var out = new ArrayList<Fight.Transition>();
        double amount = e.fight.damage(e.fight.maxHp() * points / 100.0, out);
        for (Member m : crew) {
            m.damage += amount / crew.size();
            e.fx.hud.hit(m.uuid, amount / crew.size());
            m.activity(e.mgr.now());
        }
        e.fx.feedback.bigImpact(e.bossRig.location(), .6);
        e.handle(out);
    }

    private void heal(Player p, int amount) {
        var max = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        if (max != null && p.getHealth() < max.getValue())
            p.heal(amount, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.CUSTOM);
    }

    private void hurt(Member m, Player p, boolean mud) {
        if (p.isDead() || p.getHealth() <= 0) return;
        var h = state();
        var b = e.bb.balance();
        int amount =
                mud
                        ? b.integer("boss.raft.mud_damage", 3)
                        : b.integer("boss.raft.impact_damage", 5)
                                + (h.move() == Move.BREACH || h.move() == Move.SURGE ? 2 : 0);
        var wound =
                RaftHunt.Wound.resolve(p.getHealth(), Math.clamp(amount + (e.hard ? 1 : 0), 1, 40));
        p.setHealth(wound.remaining());
        e.fx.playerHit(m.uuid, mud);
        p.playSound(BossItems.loc(p), Sound.ENTITY_PLAYER_HURT, 1, .85f);
        if (wound.down()) e.downs.knockDown(m, p);
    }

    private void strain(int amount) {
        var out = new ArrayList<Fight.Transition>();
        if (e.fight.state() == EncounterState.FINAL_TUG) e.fight.tugHullDamage(amount, out);
        else e.fight.hullDamage(amount, out);
        e.handle(out);
    }

    private void impact(RaftHunt h, long now) {
        e.ship.tilt(h.side() * 3.5, 46);
        e.ship.jolt(.1);
        e.fx.shake(.55);
        effects.splash();
        boolean hit = false;
        for (Player p : e.onlinePlayers()) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null || !active(p, m, now)) continue;
            Location at = BossItems.loc(p).subtract(e.deckSpawn());
            if (h.unsafe(at.getX(), at.getZ())) {
                if (!h.first()) {
                    hit = true;
                    hurt(m, p, false);
                }
            } else if (now - m.lastActivity <= e.bb.activeWindowTicks()) m.evasion++;
        }
        if (!h.first() && (hit || !h.braced())) {
            int cost = (hit ? (e.hard ? 11 : 8) : 0) + (!h.braced() ? (e.hard ? 10 : 7) : 0);
            strain(cost);
        }
    }

    void finishCapture() {
        if (closing() && !e.finished()) {
            e.handle(e.fight.end(EncounterState.CLEARED, "captured"));
        }
    }

    void tick(long now) {
        if (now % 5 == 0) crewHud.update(now);
        if (closing()) {
            if (state().left(now) == 0) {
                finishCapture();
                return;
            }
            e.camera.tick(now);
            e.ship.tick(now);
            if (state().left(now) == 24) {
                e.ship.jolt(.1);
                e.ship.tilt(-3.5, 16);
                effects.splash();
            }
            effects.move(state(), now);
            return;
        }
        var rig = e.bossRig.instance();
        if (rig == null
                || !rig.isValid()
                || (now % 10 == 0
                        && rig.entities().stream()
                                .noneMatch(
                                        part ->
                                                part instanceof org.bukkit.entity.ItemDisplay item
                                                        && !item.getItemStack()
                                                                .getType()
                                                                .isAir()))) {
            if (missingSince < 0) missingSince = now;
            if (now - missingSince >= 20) {
                e.broadcast("raft.missing");
                e.handle(e.fight.end(EncounterState.ABORTED, "rig_missing"));
            }
            return;
        }
        if (now % 10 == 0) missingSince = -1;
        if (missingSince >= 0) return;
        if (e.fight.state() == EncounterState.INTRO) {
            if (e.fight.elapsed() % 20 == 0) effects.splash();
            return;
        }
        if (e.fight.state() != EncounterState.COUNTER
                && e.fight.state() != EncounterState.FINAL_TUG) return;
        var h = state();
        var players = e.onlinePlayers().stream().filter(p -> e.inArena(BossItems.loc(p))).toList();
        Step before = h.step();
        if (h.tick(
                now,
                e.fight.hpRatio(),
                players.stream().anyMatch(p -> p.getPing() >= 150),
                (int)
                        players.stream()
                                .filter(
                                        p -> {
                                            Member member = e.members.get(p.getUniqueId());
                                            return member != null && active(p, member, now);
                                        })
                                .count())) {
            switch (h.step()) {
                case SWIM -> {
                    if (before == Step.OPEN) e.patterns.checkStages(now);
                    if (before == Step.REEL) {
                        strain(7);
                        if (e.finished()) return;
                    }
                    if (before == Step.REEL || before == Step.IMPACT) e.broadcast("raft.retry");
                }
                case MUD -> {
                    effects.animate("mud_spit");
                    mud(players, now);
                }
                case DIVE -> effects.animate("dive");
                case WARN -> {
                    pools.removeIf(
                            pool -> {
                                var offset = pool.at().clone().subtract(e.deckSpawn());
                                return h.rings().stream()
                                        .anyMatch(
                                                r ->
                                                        Math.hypot(
                                                                        offset.getX() - r.x(),
                                                                        offset.getZ() - r.z())
                                                                < 3.7);
                            });
                    effects.warn(h);
                }
                case IMPACT -> {
                    effects.animate(h.move() == Move.SWEEP ? "tail_sweep" : "emerge");
                    impact(h, now);
                    if (e.finished()) return;
                }
                case OPEN -> {
                    trail.clear();
                    effects.splash();
                    if (h.braced()) {
                        var crew =
                                e.members.values().stream()
                                        .filter(m -> h.held(m.uuid) == 16)
                                        .toList();
                        damage(3, crew);
                        if (e.finished()) return;
                    }
                }
                case REEL -> {
                    effects.splash();
                    e.broadcast("raft.reel");
                }
                default -> {}
            }
            stations.update(h, now, repairReady(now));
        }
        if (h.step() == Step.WARN && !h.first()) {
            long left = h.left(now);
            if (left == 30 || left == 15 || left == 5) {
                for (Player p : players)
                    p.playSound(
                            BossItems.loc(p),
                            Sound.BLOCK_NOTE_BLOCK_BASEDRUM,
                            .8f,
                            left == 30 ? .7f : left == 15 ? 1f : 1.4f);
            }
        }
        if (h.step() == Step.IMPACT && h.left(now) == 18) {
            e.ship.jolt(.1);
            effects.splash();
        }
        if (h.step() == Step.MUD && h.left(now) == 52) mud(players, now);
        effects.move(h, now);
        if (h.step() == Step.OPEN) {
            trail.addLast(e.bossRig.location().add(0, .8, 0));
            if (trail.size() > 7) trail.removeFirst();
        }
        pools.removeIf(pool -> now >= pool.lands() + 240);
        if (now % 5 == 0) {
            stations.update(h, now, repairReady(now));
            if (h.step() == Step.WARN) effects.mark(h);
            for (var pool : pools) effects.mud(pool.at(), now < pool.lands());
        }
        for (Player p : players) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null || !active(p, m, now)) continue;
            Location at = BossItems.loc(p);
            Location local = at.clone().subtract(e.deckSpawn());
            if (h.step() == Step.WARN
                    && Math.abs(local.getY()) <= 1.5
                    && h.hold(m.uuid, local.getX(), local.getZ())) {
                m.tensionTicks += 16;
                m.braces++;
                m.activity(now);
                effects.lock(p, h);
            }
            if (pools.stream()
                    .anyMatch(
                            pool -> now == pool.lands() && at.distanceSquared(pool.at()) < 3.24)) {
                hurt(m, p, true);
                if (m.fallen(now)) continue;
            }
            if (now % 5 != 0) continue;
            Location prev = last.put(m.uuid, at);
            if (prev != null && Math.hypot(at.getX() - prev.getX(), at.getZ() - prev.getZ()) > .35)
                m.activity(now);
            for (var pool : pools)
                if (now >= pool.lands() && at.distanceSquared(pool.at()) < 3.24)
                    p.addPotionEffect(
                            new PotionEffect(PotionEffectType.SLOWNESS, 12, 0, false, false));
            if (m.input.sneak()
                    && e.members.values().stream().anyMatch(ally -> ally.rescueTicks > 0)) continue;
            String key =
                    switch (h.step()) {
                        case SWIM ->
                                h.metres() > 0
                                        ? "tug"
                                        : h.first()
                                                ? "guide_short"
                                                : h.stage() > 0 && h.lures() > 0
                                                        ? "choose"
                                                        : "swim";
                        case MUD -> "mud";
                        case DIVE -> "dive";
                        case WARN -> warningHint(h, m.uuid);
                        case IMPACT -> h.braced() ? "braced" : "evade";
                        case OPEN ->
                                h.hit(m.uuid)
                                        ? "done"
                                        : h.canLink(now) ? "link" : h.braced() ? "head" : "flank";
                        case REEL -> "reel";
                        case CLOSING -> "closing";
                    };
            e.mgr.api()
                    .ui()
                    .actionBar(
                            p,
                            e.msg(
                                    "raft." + key,
                                    Placeholder.unparsed(
                                            "seconds", String.valueOf((h.left(now) + 19) / 20)),
                                    Placeholder.unparsed(
                                            "hold", String.valueOf(h.held(m.uuid) * 100 / 16)),
                                    Placeholder.unparsed("metres", String.valueOf(h.metres()))));
        }
    }

    private static String warningHint(RaftHunt h, UUID id) {
        if (h.braced()) return "braced";
        if (h.held(id) == 16) return "waiting";
        if (h.rings().size() == 2) return "split";
        if (h.move() == Move.RAM) return h.side() < 0 ? "right" : "left";
        return h.ringZ() < 0 ? "front" : "back";
    }

    private void mud(java.util.List<Player> players, long now) {
        if (players.isEmpty()) return;
        var at = BossItems.loc(players.get(e.random.nextInt(players.size())));
        at.setY(e.deckSpawn().getY());
        pools.add(new Pool(at, now + 50));
    }
}
