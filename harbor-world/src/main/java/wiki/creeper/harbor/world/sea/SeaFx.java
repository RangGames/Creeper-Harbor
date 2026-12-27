package wiki.creeper.harbor.world.sea;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.SeaLevel;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ActiveSeaEvent;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.content.SeaEventFx;
import wiki.creeper.harbor.world.geo.Polygon;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Shader presentation of sea events (Core FxService sea block, {@link SeaFxLayout}, proposed).
 * Every few ticks each player in an event's waters gets the most relevant event in their block: the
 * warning on the horizon before the start, the storm, ghost ship, migration, tournament zone or
 * celebration while it runs, and a short fade when it ends or the player leaves. Bolts, flashes and
 * bursts go to the effect table. Players with presentation intensity 0 get nothing here and keep
 * the plain version (vanilla lightning, weather, sounds, chat). Main thread only.
 */
final class SeaFx {

    private static final int PERIOD = 5;

    /** Players this close share one anchor (one ghost ship, one celebration column). */
    private static final double SPOT_SHARE = 150;

    private static final long SPOT_IDLE = 200;

    /** Phase stamps are kept younger than this (stamps wrap every 24000 ticks). */
    private static final long RESTAMP_AFTER = 6000;

    private static final long RESTAMP_TO = 1200;

    /** What one player should see. */
    private record Target(
            ActiveSeaEvent event,
            SeaEventFx fx,
            int type,
            int phase,
            double strength,
            double x,
            double z,
            double radius,
            int dir,
            int variant,
            int score) {}

    /** What the player's block holds. */
    private static final class Shown {
        String runId = "";
        int phase;
        long phaseAt;
        long endUntil;
        double strength;
        @Nullable Target last;
    }

    private static final class Spot {
        final World world;
        final double x;
        final double z;
        long used;

        Spot(World world, double x, double z) {
            this.world = world;
            this.x = x;
            this.z = z;
        }
    }

    private final WorldKit kit;
    private final RegionManager regions;
    private final SeaEventManager events;
    private final Map<UUID, Shown> shown = new HashMap<>();
    private final Map<String, List<Spot>> spots = new HashMap<>();
    private long tick;

    SeaFx(WorldKit kit, RegionManager regions, SeaEventManager events) {
        this.kit = kit;
        this.regions = regions;
        this.events = events;
    }

    void start() {
        var _ = kit.tasks().timer(PERIOD, PERIOD, this::update);
    }

    void shutdown() {
        FxService fx = kit.api().fx();
        for (UUID id : shown.keySet()) {
            Player p = Bukkit.getPlayer(id);
            FxService.View v = p == null ? null : fx.view(p, FxOption.WEATHER);
            if (v != null) {
                v.clear(FxShared.SEA_BASE, FxShared.SEA_SIZE);
            }
        }
        shown.clear();
        spots.clear();
    }

    /** Whether the player sees the shader version (the plain warning lightning is skipped). */
    boolean enabled(Player player) {
        return kit.api().fx().enabled(player, FxOption.WEATHER);
    }

    // ------------------------------------------------------------------ Lifecycle hooks

    /** The event started: an opening flourish for the players who see it. */
    void started(ActiveSeaEvent e) {
        FxService fx = kit.api().fx();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Target t = pick(p);
            if (t == null || !t.event().runId().equals(e.runId())) {
                continue;
            }
            FxService.View v = fx.view(p, FxOption.WEATHER);
            if (v == null) {
                continue;
            }
            double y = water(p.getWorld());
            Location at = new Location(p.getWorld(), t.x(), y, t.z());
            int rgb = t.fx().color();
            switch (e.type()) {
                case STORM -> {
                    v.effect(effect(SeaFxLayout.K_FLASH, 1, at, 0, 0, 0, 14, rgb));
                    v.effect(bolt(t.strength() > 0 ? near(p, 40) : at, rgb));
                }
                case GHOST_SHIP -> {
                    Location ship = shipAt(p.getWorld(), t);
                    v.effect(effect(SeaFxLayout.K_BOLT, 1, ship, 1.4, 70, rnd(), 16, rgb));
                    v.effect(effect(SeaFxLayout.K_FLASH, 0, ship, 0, 0, 0, 12, rgb));
                    v.effect(effect(FxShared.K_IMPACT, 0, ship, 1, 0, 0, 6, rgb));
                }
                case MIGRATION ->
                        v.effect(effect(FxShared.K_RIPPLE, 0, near(p, 6), 22, 4, 0, 60, rgb));
                case TOURNAMENT -> burst(v, p, t, 0);
                case SPECIAL -> {
                    v.effect(effect(FxShared.K_PILLAR, 0, at, 2.5, 40, 0, 120, rgb));
                    v.effect(
                            effect(FxShared.K_SPARK, 0, at.clone().add(0, 1, 0), 3, 0, 0, 40, rgb));
                }
            }
        }
    }

    /** The event ended (or was cancelled): the tournament closes with another burst. */
    void ended(ActiveSeaEvent e) {
        if (e.type() != SeaEventType.TOURNAMENT) {
            return;
        }
        FxService fx = kit.api().fx();
        for (Map.Entry<UUID, Shown> entry : shown.entrySet()) {
            Shown s = entry.getValue();
            Target t = s.last;
            Player p = Bukkit.getPlayer(entry.getKey());
            if (t == null || p == null || !s.runId.equals(e.runId())) {
                continue;
            }
            FxService.View v = fx.view(p, FxOption.WEATHER);
            if (v != null) {
                burst(v, p, t, 1);
            }
        }
    }

    /** A storm bolt struck at {@code at} (the vanilla effect is struck as well). */
    void lightning(Location at, boolean hit) {
        int rgb = 0xCFE0FF;
        FxService fx = kit.api().fx();
        fx.effect(bolt(at, rgb), 220, FxOption.WEATHER);
        fx.effect(
                effect(SeaFxLayout.K_FLASH, hit ? 0 : 1, at, 70, 0, 0, 12, rgb),
                220,
                FxOption.WEATHER);
        if (hit) {
            fx.effect(effect(FxShared.K_SHOCK, 0, at, 4, 0, 0, 14, rgb), 60, FxOption.WEATHER);
        }
    }

    /** A ghost pirate wave (captain: a bigger strike and an impact frame). */
    void ghostWave(ActiveSeaEvent e, List<Player> players, boolean captain) {
        FxService fx = kit.api().fx();
        for (Player p : players) {
            Shown s = shown.get(p.getUniqueId());
            if (s == null || !s.runId.equals(e.runId())) {
                continue;
            }
            Target t = s.last;
            FxService.View v = fx.view(p, FxOption.WEATHER);
            if (t == null || v == null) {
                continue;
            }
            Location ship = shipAt(p.getWorld(), t);
            int rgb = t.fx().color();
            v.effect(effect(SeaFxLayout.K_BOLT, 1, ship, captain ? 1.6 : 1.0, 60, rnd(), 14, rgb));
            v.effect(effect(SeaFxLayout.K_FLASH, 1, ship, 0, 0, 0, 10, rgb));
            if (captain) {
                v.effect(effect(FxShared.K_IMPACT, 0, ship, 1, 0, 0, 5, rgb));
                v.effect(effect(FxShared.K_SHOCK, 0, ship, 14, 0, 0, 24, rgb));
            }
        }
    }

    // ------------------------------------------------------------------ Every few ticks

    private void update() {
        tick += PERIOD;
        FxService fx = kit.api().fx();
        Set<UUID> online = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            online.add(id);
            Target t = pick(p);
            Shown cur = shown.get(id);
            if (t == null && cur == null) {
                continue;
            }
            FxService.View v = fx.view(p, FxOption.WEATHER);
            if (v == null) {
                shown.remove(id);
                continue;
            }
            long gt = p.getWorld().getGameTime();
            if (t == null) {
                if (cur != null) {
                    fadeOut(v, cur, gt, id);
                }
                continue;
            }
            if (cur == null) {
                cur = new Shown();
                shown.put(id, cur);
            }
            boolean sameRun = cur.runId.equals(t.event().runId());
            if (!sameRun || cur.phase != t.phase()) {
                if (!sameRun) {
                    cur.strength = t.phase() == SeaFxLayout.P_WARN ? t.strength() : 0;
                }
                cur.runId = t.event().runId();
                cur.phase = t.phase();
                cur.phaseAt = gt;
                v.stamp(FxShared.SEA_BASE + SeaFxLayout.S_START);
            } else if (gt - cur.phaseAt > RESTAMP_AFTER || gt < cur.phaseAt) {
                cur.phaseAt = gt - RESTAMP_TO;
                v.set(FxShared.SEA_BASE + SeaFxLayout.S_START, FxShared.stamp(cur.phaseAt));
            }
            cur.strength += Math.clamp(t.strength() - cur.strength, -0.2, 0.2);
            cur.last = t;
            write(v, p.getWorld(), t, cur);
        }
        shown.keySet().removeIf(id -> !online.contains(id));
        for (List<Spot> list : spots.values()) {
            list.removeIf(s -> tick - s.used > SPOT_IDLE);
        }
        spots.values().removeIf(List::isEmpty);
    }

    private void fadeOut(FxService.View v, Shown cur, long gt, UUID id) {
        if (cur.phase != SeaFxLayout.P_END) {
            cur.phase = SeaFxLayout.P_END;
            cur.endUntil = gt + SeaFxLayout.END_TICKS + PERIOD;
            Target t = cur.last;
            if (t != null) {
                v.set(
                        FxShared.SEA_BASE + SeaFxLayout.S_KIND,
                        SeaFxLayout.kind(t.type(), SeaFxLayout.P_END, t.dir(), t.variant()));
            }
            v.stamp(FxShared.SEA_BASE + SeaFxLayout.S_START);
        } else if (gt >= cur.endUntil || gt < cur.endUntil - 1000) {
            v.clear(FxShared.SEA_BASE, FxShared.SEA_SIZE);
            shown.remove(id);
        }
    }

    private void write(FxService.View v, World world, Target t, Shown cur) {
        int base = FxShared.SEA_BASE;
        v.set(
                base + SeaFxLayout.S_KIND,
                SeaFxLayout.kind(t.type(), t.phase(), t.dir(), t.variant()));
        v.set(base + SeaFxLayout.S_STRENGTH, FxShared.ratio(cur.strength));
        v.setPos(base + SeaFxLayout.S_X, t.x(), water(world), t.z());
        v.set(base + SeaFxLayout.S_RADIUS, FxShared.len(t.radius()));
        v.set(base + SeaFxLayout.S_COLOR, FxShared.rgb565(t.fx().color()));
    }

    // ------------------------------------------------------------------ Choosing the event

    /** The most relevant warned or running event in the player's waters, or null. */
    private @Nullable Target pick(Player p) {
        Optional<RegionId> here = regions.current(p.getUniqueId());
        Target best = null;
        for (ActiveSeaEvent e : events.all()) {
            RegionId r = e.region();
            if (r != null && here.filter(r::equals).isEmpty()) {
                continue;
            }
            Optional<SeaEventDef> def =
                    kit.api().content().snapshot().get(SeaEventDef.TYPE, e.eventId());
            if (def.isEmpty()) {
                continue;
            }
            Target t = target(p, e, def.get());
            if (t != null && (best == null || t.score() > best.score())) {
                best = t;
            }
        }
        return best;
    }

    private @Nullable Target target(Player p, ActiveSeaEvent e, SeaEventDef def) {
        SeaEventFx fx = def.fx();
        int type = SeaFxLayout.type(e.type());
        boolean warn = e.phase() == ActiveSeaEvent.Phase.WARN;
        int phase = warn ? SeaFxLayout.P_WARN : SeaFxLayout.P_ACTIVE;
        int hash = e.runId().hashCode();
        int dir = Math.floorMod(hash, SeaFxLayout.DIR_STEPS);
        int variant = (hash >>> 8) & SeaFxLayout.V_REVERSE;
        double px = p.getX();
        double pz = p.getZ();
        double rad = SeaFxLayout.dirRadians(dir);
        double hx = px + Math.sin(rad) * 300;
        double hz = pz + Math.cos(rad) * 300;
        double progress = warnProgress(e, def);
        int score = warn ? 0 : 10;
        return switch (e.type()) {
            case STORM -> storm(p, e, fx, phase, dir, progress, score);
            case GHOST_SHIP, MIGRATION, SPECIAL -> {
                int prio =
                        e.type() == SeaEventType.GHOST_SHIP
                                ? 4
                                : e.type() == SeaEventType.MIGRATION ? 3 : 2;
                if (warn) {
                    yield new Target(e, fx, type, phase, progress, hx, hz, 0, dir, variant, prio);
                }
                double offset = e.type() == SeaEventType.SPECIAL ? 20 : 0;
                Spot s = spot(e.runId(), p, rad, offset);
                yield new Target(
                        e, fx, type, phase, 1, s.x, s.z, fx.size(), dir, variant, score + prio);
            }
            case TOURNAMENT -> {
                SeaEventFx.Zone zone = fx.zone();
                World zw =
                        zone == null
                                ? null
                                : kit.index()
                                        .get(zone.region())
                                        .map(x -> kit.bukkitWorld(x.def().world()))
                                        .orElse(null);
                if (zone == null || zw == null || !zw.equals(p.getWorld())) {
                    // No zone here: only the warning beams (nothing to draw while it runs)
                    yield warn
                            ? new Target(e, fx, type, phase, progress, hx, hz, 0, dir, 0, 0)
                            : null;
                }
                double d = Math.hypot(zone.x() - px, zone.z() - pz);
                if (warn) {
                    boolean far = d > 60;
                    yield new Target(
                            e,
                            fx,
                            type,
                            phase,
                            progress,
                            far ? zone.x() : hx,
                            far ? zone.z() : hz,
                            0,
                            dir,
                            0,
                            1);
                }
                double reach = Math.max(fx.reach(), 1);
                double strength = Math.clamp(1 - (d - zone.radius()) / reach, 0, 1);
                if (strength <= 0) {
                    yield null;
                }
                yield new Target(
                        e,
                        fx,
                        type,
                        phase,
                        strength,
                        zone.x(),
                        zone.z(),
                        zone.radius(),
                        dir,
                        0,
                        score + 2);
            }
        };
    }

    /** Storm: anchored to the nearest point of its waters; deep inside means full strength. */
    private @Nullable Target storm(
            Player p,
            ActiveSeaEvent e,
            SeaEventFx fx,
            int phase,
            int dir,
            double progress,
            int score) {
        double px = p.getX();
        double pz = p.getZ();
        double rad = SeaFxLayout.dirRadians(dir);
        Polygon shape = null;
        RegionId region = e.region();
        if (region != null) {
            Optional<WorldIndex.Entry> entry = kit.index().get(region);
            if (entry.isEmpty()
                    || !p.getWorld().equals(kit.bukkitWorld(entry.get().def().world()))) {
                return null;
            }
            shape = entry.get().polygon();
            String area = e.area();
            for (WorldIndex.AreaShape a : entry.get().areas()) {
                if (a.area().id().equals(area)) {
                    shape = a.polygon();
                }
            }
        }
        double nx = shape == null ? px : Math.clamp(px, shape.minX(), shape.maxX());
        double nz = shape == null ? pz : Math.clamp(pz, shape.minZ(), shape.maxZ());
        double dist = Math.hypot(px - nx, pz - nz);
        double reach = Math.max(fx.reach(), 1);
        int t = SeaFxLayout.T_STORM;
        if (phase == SeaFxLayout.P_WARN) {
            double cx = nx;
            double cz = nz;
            if (dist < 48 && shape != null) {
                cx = (shape.minX() + shape.maxX()) / 2;
                cz = (shape.minZ() + shape.maxZ()) / 2;
            }
            if (Math.hypot(cx - px, cz - pz) < 48) {
                cx = px + Math.sin(rad) * 300;
                cz = pz + Math.cos(rad) * 300;
            }
            return new Target(e, fx, t, phase, progress, cx, cz, reach, dir, 0, 5);
        }
        boolean inside =
                events.stormAt(WorldKit.loc(p))
                        .filter(x -> x.runId().equals(e.runId()))
                        .isPresent();
        double strength = inside ? 1 : Math.clamp(1 - dist / reach, 0, 1) * 0.8;
        double cx = inside ? px : nx;
        double cz = inside ? pz : nz;
        return new Target(
                e, fx, t, phase, strength, cx, cz, reach, dir, 0, score + (strength > 0 ? 5 : 1));
    }

    private static double warnProgress(ActiveSeaEvent e, SeaEventDef def) {
        long total = Math.max(def.warnMinutes() * 60L, 1);
        long left = Duration.between(Instant.now(), e.startsAt()).toSeconds();
        return Math.clamp(1 - (double) left / total, 0, 1);
    }

    private Spot spot(String runId, Player p, double rad, double offset) {
        List<Spot> list = spots.computeIfAbsent(runId, r -> new ArrayList<>());
        World w = p.getWorld();
        Spot best = null;
        double bestD = SPOT_SHARE * SPOT_SHARE;
        for (Spot s : list) {
            if (!s.world.equals(w)) {
                continue;
            }
            double dx = s.x - p.getX();
            double dz = s.z - p.getZ();
            double d2 = dx * dx + dz * dz;
            if (d2 < bestD) {
                bestD = d2;
                best = s;
            }
        }
        if (best == null) {
            best =
                    new Spot(
                            w,
                            p.getX() + Math.sin(rad) * offset,
                            p.getZ() + Math.cos(rad) * offset);
            list.add(best);
        }
        best.used = tick;
        return best;
    }

    // ------------------------------------------------------------------ Helpers

    private void burst(FxService.View v, Player p, Target t, int style) {
        int rgb = t.fx().color();
        if (t.radius() > 1) {
            Location c = new Location(p.getWorld(), t.x(), water(p.getWorld()), t.z());
            v.effect(effect(SeaFxLayout.K_BURST, style, c, t.radius(), 14, 0, 40, rgb));
            v.effect(effect(FxShared.K_STREAKS, 0, c.clone().add(0, 2, 0), 6, 18, 0, 30, rgb));
        }
        v.effect(effect(SeaFxLayout.K_FLASH, 1, WorldKit.loc(p), 0, 0, 0, 12, rgb));
    }

    /** Ghost ship position now (same orbit as the shader). */
    private Location shipAt(World world, Target t) {
        double a =
                SeaFxLayout.shipAngle(
                        FxShared.stamp(world.getGameTime()),
                        t.dir(),
                        (t.variant() & SeaFxLayout.V_REVERSE) != 0);
        return new Location(
                world,
                t.x() + Math.sin(a) * t.radius(),
                water(world),
                t.z() + Math.cos(a) * t.radius());
    }

    private static FxService.Effect bolt(Location at, int rgb) {
        return effect(SeaFxLayout.K_BOLT, 1, at, 1.0, 80, rnd(), 14, rgb);
    }

    private static FxService.Effect effect(
            int kind,
            int style,
            Location at,
            double size,
            double aux,
            double dir,
            int ticks,
            int rgb) {
        return new FxService.Effect(kind, style, at, size, aux, dir, ticks, rgb);
    }

    private Location near(Player p, double distance) {
        Location eye = WorldKit.loc(p);
        double yaw = Math.toRadians(-eye.getYaw()) + (rnd() - Math.PI) * 0.4;
        return new Location(
                p.getWorld(),
                eye.getX() + Math.sin(yaw) * distance,
                water(p.getWorld()),
                eye.getZ() + Math.cos(yaw) * distance);
    }

    private static double rnd() {
        return ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
    }

    /** Water surface height (same as Core's header). */
    private double water(World world) {
        return SeaLevel.surface(world, kit.api().content().snapshot().single(Balance.TYPE));
    }
}
