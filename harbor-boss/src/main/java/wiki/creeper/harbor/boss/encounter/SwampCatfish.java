package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.Locale;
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
    private final RaftEffects effects;
    private @Nullable RaftHunt hunt;
    private long repairedAt = -1000;
    private double targetX;
    private double targetZ;
    private long mudUntil;
    private double mudX;
    private double mudZ;
    private final java.util.Map<UUID, Location> lastPosition = new java.util.HashMap<>();
    private final java.util.Map<UUID, Long> clicks = new java.util.HashMap<>();
    private final java.util.Set<UUID> setters = new java.util.HashSet<>();

    SwampCatfish(Encounter e) {
        this.e = e;
        stations = new RaftStations(e);
        effects = new RaftEffects(e);
    }

    boolean enabled() {
        return e.def.id().id().path().equals("boss/swamp_catfish");
    }

    void spawn() {
        stations.spawn();
    }

    void show(Player p) {
        stations.show(p);
    }

    void remove() {
        stations.remove();
    }

    private RaftHunt state() {
        if (hunt == null)
            hunt =
                    new RaftHunt(
                            e.random,
                            e.bb.balance().integer("boss.raft.haul_ticks", 160),
                            e.bb.balance().integer("boss.raft.warning_ticks", 60));
        return hunt;
    }

    void begin() {
        state().begin(e.mgr.now());
        e.broadcast("raft.guide");
        effects.animate("emerge");
    }

    void net() {
        state().net(e.mgr.now());
        mudUntil = 0;
        e.hud.titleAll("raft.net_title", "raft.net_hint");
        e.broadcast("raft.net_hint");
        effects.splash();
        stations.update(state(), e.mgr.now(), false);
    }

    double progress() {
        RaftHunt h = hunt;
        if (h == null) return 0;
        return switch (h.step()) {
            case TRAPPED -> h.hauled() ? 1 : 1 - h.progress(e.mgr.now());
            case NET, CLOSING -> (h.set(1) ? .5 : 0) + (h.set(2) ? .5 : 0);
            default -> h.ready() ? 1 : h.set(1) || h.set(2) ? .5 : 0;
        };
    }

    private boolean repairReady(long now) {
        return now - repairedAt >= e.bb.balance().integer("boss.raft.repair_ticks", 500);
    }

    void click(Player p, int index) {
        UUID id = p.getUniqueId();
        Member m = e.members.get(id);
        long now = e.mgr.now();
        if (m == null
                || !m.present()
                || m.fallen(now)
                || e.camera.watching(id)
                || !stations.near(p, index)
                || now - clicks.getOrDefault(id, -100L) < 5) return;
        if (e.fight.state() != EncounterState.COUNTER
                && e.fight.state() != EncounterState.FINAL_TUG) return;
        clicks.put(id, now);
        if (index == 3) {
            if (e.fight.state() != EncounterState.COUNTER || !repairReady(now)) return;
            int n = e.fight.repair(e.bb.balance().integer("boss.raft.repair_amount", 16));
            if (n > 0) {
                repairedAt = now;
                m.repair += n;
                m.activity(now);
                e.broadcast("raft.repaired", Placeholder.unparsed("amount", String.valueOf(n)));
            } else e.send(id, "raft.full");
            return;
        }
        RaftHunt h = state();
        var use = h.use(id, index, now);
        switch (use) {
            case WAIT -> {
                return;
            }
            case NEED_BAIT, CARRYING -> {
                e.send(id, use == RaftHunt.Use.NEED_BAIT ? "raft.need" : "raft.carry");
                return;
            }
            case TAKEN -> e.send(id, "raft.carry");
            case SET, READY -> {
                setters.add(id);
                e.broadcast(use == RaftHunt.Use.SET ? "raft.more" : "raft.ready");
            }
            case HAUL -> {
                setters.add(id);
                e.counters++;
                var out = new ArrayList<Fight.Transition>();
                int turns =
                        Math.clamp(e.bb.balance().integer("boss.raft.hauls", 7), 4, 10)
                                + (e.hard ? 1 : 0);
                double amount = Math.ceil(e.fight.maxHp() / turns);
                double damage = e.fight.damage(amount, out);
                for (UUID who : setters) {
                    Member member = e.members.get(who);
                    if (member != null) {
                        member.damage += damage / setters.size();
                        member.activity(now);
                    }
                }
                e.fx.hud.hit(id, damage);
                e.fx.feedback.bigImpact(e.bossRig.location(), .7);
                effects.splash();
                e.ship.jolt(.09);
                e.fx.shake(.3);
                e.broadcast(
                        "raft.success",
                        Placeholder.unparsed("amount", String.valueOf(Math.round(damage))));
                e.handle(out);
            }
            case FASTEN -> {
                m.evasion++;
                e.broadcast("raft.one");
            }
            case CLOSED -> {
                m.evasion++;
                e.camera.shot(BossCamera.Shot.FINISH);
                effects.animate("emerge");
                e.bossRig.roar();
                e.broadcast("raft.closing");
            }
        }
        m.activity(now);
        p.playSound(BossItems.loc(p), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.35f);
        stations.update(h, now, repairReady(now));
    }

    void tick(long now) {
        if (e.fight.state() != EncounterState.COUNTER
                && e.fight.state() != EncounterState.FINAL_TUG) return;
        RaftHunt h = state();
        if (h.step() == Step.CLOSING && h.left(now) <= 0) {
            e.handle(e.fight.end(EncounterState.CLEARED, "captured"));
            return;
        }
        // Keep the bait setter involved throughout the actual lure and recovery.
        if (h.step() == Step.LURE || h.step() == Step.TRAPPED) {
            for (UUID id : setters)
                e.member(id).filter(Member::present).ifPresent(m -> m.activity(now));
        }
        Step old = h.step();
        if (h.tick(now, e.fight.hpRatio(), e.latencySlow)) {
            if (old == Step.TRAPPED) {
                setters.clear();
                if (!h.hauled()) e.broadcast("raft.missed");
                e.patterns.checkStages(now);
            }
            switch (h.step()) {
                case WARN -> {
                    var players =
                            e.onlinePlayers().stream()
                                    .filter(
                                            p ->
                                                    e.inArena(BossItems.loc(p))
                                                            && !e.camera.watching(p.getUniqueId()))
                                    .toList();
                    if (!players.isEmpty()) {
                        Location at =
                                e.ship.level(
                                                BossItems.loc(
                                                        players.get(
                                                                e.random.nextInt(players.size()))))
                                        .subtract(e.ship.level(e.deckSpawn()));
                        targetX = at.getX();
                        targetZ = at.getZ();
                    }
                    effects.warn(h);
                }
                case ATTACK ->
                        effects.animate(
                                switch (h.move()) {
                                    case MUD -> "mud_spit";
                                    case SWEEP -> "tail_sweep";
                                    default -> "emerge";
                                });
                case LURE -> {
                    effects.warn(h);
                    effects.animate("dive");
                }
                case TRAPPED -> {
                    effects.splash();
                    effects.animate("emerge");
                    e.broadcast("raft.trapped");
                }
                default -> {}
            }
        }
        if (h.hitNow(now)) {
            resolve(h, now);
            if (e.finished()) return;
        }
        effects.move(h, now);
        if (now % 5 == 0) {
            stations.update(h, now, repairReady(now));
            boolean danger =
                    h.step() == Step.WARN || h.step() == Step.LURE || h.step() == Step.ATTACK;
            if (danger) effects.mark(h, targetX, targetZ);
            if (mudUntil > now) effects.mud(mudX, mudZ);
            for (Player p : e.onlinePlayers()) {
                var m = e.members.get(p.getUniqueId());
                if (m == null
                        || !m.present()
                        || !e.inArena(BossItems.loc(p))
                        || m.fallen(now)
                        || e.camera.watching(m.uuid)) continue;
                Location here = e.ship.level(BossItems.loc(p));
                Location prior = lastPosition.put(m.uuid, here);
                if (prior != null
                        && Math.hypot(here.getX() - prior.getX(), here.getZ() - prior.getZ()) > .45)
                    m.activity(now);
                if (mudUntil > now) {
                    Location offset =
                            e.ship.level(BossItems.loc(p)).subtract(e.ship.level(e.deckSpawn()));
                    if (Math.hypot(offset.getX() - mudX, offset.getZ() - mudZ) < 2.6)
                        p.addPotionEffect(
                                new PotionEffect(PotionEffectType.SLOWNESS, 12, 0, false, false));
                }
                String key =
                        switch (h.step()) {
                            case NET -> "net_hint";
                            case CLOSING -> "closing";
                            case LURE -> "evade";
                            case TRAPPED -> h.hauled() ? "done" : "pull";
                            case WARN, ATTACK -> h.move().name().toLowerCase(Locale.ROOT);
                            case SWIM ->
                                    h.ready()
                                            ? "ready"
                                            : h.carrying(m.uuid)
                                                    ? "carry"
                                                    : h.set(1) || h.set(2) ? "more" : "fetch";
                        };
                e.mgr.api()
                        .ui()
                        .actionBar(
                                p,
                                e.msg(
                                        "raft." + key,
                                        Placeholder.unparsed(
                                                "seconds",
                                                String.valueOf((h.left(now) + 19) / 20))));
            }
        }
    }

    private void resolve(RaftHunt h, long now) {
        boolean lure = h.step() == Step.LURE;
        boolean mud = !lure && h.move() == Move.MUD;
        if (mud) {
            mudX = targetX;
            mudZ = targetZ;
            mudUntil = now + 120;
        }
        if (lure || h.move() == Move.RAM) {
            e.ship.tilt(h.side() * 3.5, 46);
            e.ship.jolt(.1);
        }
        e.fx.shake(lure || h.move() == Move.RAM ? .65 : .45);
        effects.splash();
        boolean hit = false;
        for (Player p : e.onlinePlayers()) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null
                    || !m.present()
                    || m.fallen(now)
                    || e.camera.watching(m.uuid)
                    || !p.getWorld().equals(e.world)) continue;
            Location at = e.ship.level(BossItems.loc(p)).subtract(e.ship.level(e.deckSpawn()));
            if (h.unsafe(at.getX(), at.getZ(), targetX, targetZ)) {
                hit = true;
                e.fx.playerHit(m.uuid, mud);
                if (!mud) e.downs.knockDown(m, p);
            } else {
                // Only active crew receive dodge credit; idle passengers never accrue it.
                if (now - m.lastActivity <= e.bb.activeWindowTicks()) m.evasion++;
            }
        }
        var out = new ArrayList<Fight.Transition>();
        if (hit) e.fight.hullDamage(e.hard ? 11 : 7, out);
        e.handle(out);
    }
}
