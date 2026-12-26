package wiki.creeper.harbor.boss.encounter;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.common.rig.Vec3;

/**
 * Third-person shots (proposed): for a few seconds at the big moments (the boss rising, the hook, a
 * new stage, the first groggy, the finish) and for the whole tug-of-war, each player watches from a
 * camera while a stand-in with their skin keeps their spot on deck. The camera is an empty display
 * seen only by that player; the player spectates it. A marker on the player puts them back if the
 * server stops mid-shot. Players can turn the shots off ({@code /보스 카메라}), and a failed shot is
 * skipped. Main thread only.
 */
final class BossCamera {

    /** Set while a player watches a shot: "world;x;y;z;yaw;pitch;gamemode". */
    static final NamespacedKey RESTORE = new NamespacedKey("harbor", "boss_camera");

    /** Player flag: no boss camera shots. */
    static final String OFF_FLAG = "boss/camera_off";

    enum Shot {
        INTRO,
        HOOKED,
        STAGE,
        GROGGY,
        FINISH,
        TUG
    }

    private static final class View {
        final ItemDisplay camera;
        final @Nullable Mannequin standIn;
        final Location origin;
        final GameMode mode;
        final CameraFlight flight;
        boolean releasing;

        View(
                ItemDisplay camera,
                @Nullable Mannequin standIn,
                Location origin,
                GameMode mode,
                CameraFlight flight) {
            this.flight = flight;
            this.camera = camera;
            this.standIn = standIn;
            this.origin = origin;
            this.mode = mode;
        }
    }

    private final Encounter e;
    private final Map<UUID, View> views = new HashMap<>();
    private @Nullable Shot holding;

    BossCamera(Encounter e) {
        this.e = e;
    }

    boolean watching(UUID player) {
        return views.containsKey(player);
    }

    /** A timed shot for every present member (world bosses: none). */
    void shot(Shot shot) {
        if (e.def.isWorld() || !e.bb.tuning().cameraEnabled() || holding == Shot.TUG) {
            return;
        }
        int ticks =
                switch (shot) {
                    case INTRO ->
                            e.catfish.enabled() ? 60 : e.bb.tuning().cameraShotTicks("intro", 4);
                    case HOOKED -> e.bb.tuning().cameraShotTicks("hooked", 3);
                    case STAGE -> e.bb.tuning().cameraShotTicks("stage", 3);
                    case GROGGY -> e.bb.tuning().cameraShotTicks("groggy", 2);
                    case FINISH -> e.bb.tuning().cameraShotTicks("finish", 4);
                    case TUG -> 0;
                };
        if (ticks <= 0) {
            return;
        }
        Location boss = e.bossRig.location().add(0, 1.0, 0);
        Location deck = e.deckSpawn();
        Vector away = deck.toVector().subtract(boss.toVector()).setY(0);
        if (away.lengthSquared() < 1e-4) {
            away = new Vector(0, 0, 1);
        }
        away.normalize();
        Vector side = new Vector(-away.getZ(), 0, away.getX());
        Location from;
        Location to;
        switch (shot) {
            case INTRO -> {
                from = boss.clone().add(side.clone().multiply(14)).add(away.clone().multiply(4));
                from.add(0, 2, 0);
                to = deck.clone().add(away.clone().multiply(5)).add(side.clone().multiply(3));
                to.add(0, 4, 0);
            }
            case HOOKED -> {
                from = boss.clone().add(away.clone().multiply(5)).add(side.clone().multiply(2));
                from.setY(e.deckSpawn().getY() - 0.3);
                to = from.clone().add(0, 1.2, 0).add(away.clone().multiply(2));
            }
            case STAGE -> {
                from = boss.clone().add(away.clone().multiply(9)).add(0, 3, 0);
                to = boss.clone().add(away.clone().multiply(6)).add(0, 1.5, 0);
            }
            case GROGGY -> {
                from = boss.clone().add(side.clone().multiply(5)).add(away.clone().multiply(3));
                from.add(0, 1, 0);
                to = from.clone().add(side.clone().multiply(-2)).add(0, 0.5, 0);
            }
            case FINISH -> {
                from = boss.clone().add(side.clone().multiply(8)).add(0, 2, 0);
                to = deck.clone().add(side.clone().multiply(10)).add(away.clone().multiply(4));
                to.add(0, 7, 0);
            }
            default -> {
                return;
            }
        }
        look(from, boss);
        look(to, boss);
        for (Player p : e.onlinePlayers()) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null || !m.present() || m.fallen(e.mgr.now()) || m.session != null) {
                continue;
            }
            begin(p, from, to, ticks);
        }
    }

    /**
     * The tug-of-war view: each player watches the deck from the side until released. Returns false
     * if the view could not be set up (the tug then runs in first person).
     */
    boolean hold() {
        if (e.def.isWorld() || !e.bb.tuning().cameraEnabled()) {
            return false;
        }
        releaseAll();
        holding = Shot.TUG;
        Location boss = e.bossRig.location();
        Location deck = e.deckSpawn();
        Vector line = boss.toVector().subtract(deck.toVector()).setY(0);
        if (line.lengthSquared() < 1e-4) {
            line = new Vector(0, 0, -1);
        }
        line.normalize();
        Vector side = new Vector(-line.getZ(), 0, line.getX());
        Location mid = deck.clone().add(boss).multiply(0.5);
        Location at = mid.clone().add(side.multiply(13)).add(0, 4.5, 0);
        look(at, mid.clone().add(0, 0.5, 0));
        boolean any = false;
        for (Player p : e.onlinePlayers()) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null || !m.present()) {
                continue;
            }
            if (begin(p, at, at, 0) != null) any = true;
        }
        if (!any) {
            holding = null;
        }
        return any;
    }

    private @Nullable View begin(Player p, Location from, Location to, int ticks) {
        UUID id = p.getUniqueId();
        if (views.containsKey(id) || e.mgr.api().flags().hasPlayer(id, OFF_FLAG)) {
            return null;
        }
        if (p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle()) {
            return null;
        }
        @Nullable ItemDisplay camera = null;
        @Nullable Mannequin standIn = null;
        try {
            // On a moving deck the spot is kept in deck terms, so they land where the deck is then
            Location here = BossItems.loc(p);
            Location origin = e.ship.active() ? e.ship.level(here) : here;
            GameMode mode = p.getGameMode();
            World w = from.getWorld();
            camera =
                    w.spawn(
                            from,
                            ItemDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                d.setVisibleByDefault(false);
                                d.setTeleportDuration(0);
                            });
            p.showEntity(e.mgr.plugin(), camera);
            standIn =
                    w.spawn(
                            here,
                            Mannequin.class,
                            m -> {
                                m.setPersistent(false);
                                m.setImmovable(true);
                                m.setInvulnerable(true);
                                m.setGravity(false);
                                m.setProfile(
                                        ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
                                m.setDescription(null);
                                m.getEquipment()
                                        .setItemInMainHand(p.getInventory().getItemInMainHand());
                            });
            p.getPersistentDataContainer()
                    .set(RESTORE, PersistentDataType.STRING, encode(here, mode));
            if (e.ship.active()) {
                e.ship.carry(standIn, origin);
            }
            var flight = new CameraFlight(pose(from), pose(to), e.mgr.now(), ticks);
            View v = new View(camera, standIn, origin, mode, flight);
            views.put(id, v);
            p.setGameMode(GameMode.SPECTATOR);
            if (views.get(id) != v) return null;
            if (p.getGameMode() != GameMode.SPECTATOR || !p.teleport(from)) {
                release(id);
                return null;
            }
            if (views.get(id) != v) return null;
            p.setSpectatorTarget(camera);
            return views.get(id) == v ? v : null;
        } catch (RuntimeException ex) {
            e.mgr.log().warn("보스 카메라 실패 ({}): {}", p.getName(), String.valueOf(ex.getMessage()));
            if (views.containsKey(id)) {
                release(id);
            } else {
                // A spawn or profile lookup can fail before the view was registered.
                if (camera != null) camera.remove();
                if (standIn != null) standIn.remove();
            }
            return null;
        }
    }

    private static CameraFlight.Pose pose(Location at) {
        return new CameraFlight.Pose(
                new Vec3(at.getX(), at.getY(), at.getZ()), at.getYaw(), at.getPitch());
    }

    void tick(long now) {
        if (views.isEmpty()) return;
        if (!e.bb.tuning().cameraEnabled()) {
            releaseAll();
            return;
        }
        for (UUID id : List.copyOf(views.keySet())) {
            View v = views.get(id);
            if (v == null) continue;
            Player p = Bukkit.getPlayer(id);
            if (p == null
                    || v.flight.expired(now)
                    || !v.camera.isValid()
                    || p.getGameMode() != GameMode.SPECTATOR
                    || e.mgr.api().flags().hasPlayer(id, OFF_FLAG)) {
                release(id);
                continue;
            }
            try {
                Entity target = p.getSpectatorTarget();
                if (target == null || !target.getUniqueId().equals(v.camera.getUniqueId())) {
                    p.setSpectatorTarget(v.camera);
                }
                // Spectator callbacks can synchronously release or replace this view.
                if (views.get(id) != v) continue;
                var segment = v.flight.advance(now);
                if (segment == null) continue;
                var at = segment.target();
                Vec3 pos = at.position();
                Location next =
                        new Location(
                                v.camera.getWorld(),
                                pos.x(),
                                pos.y(),
                                pos.z(),
                                at.yaw(),
                                at.pitch());
                v.camera.setTeleportDuration(segment.ticks());
                if (!v.camera.teleport(next) && views.get(id) == v) release(id);
            } catch (RuntimeException ex) {
                e.mgr.log()
                        .warn("보스 카메라 실패 ({}): {}", p.getName(), String.valueOf(ex.getMessage()));
                if (views.get(id) == v) release(id);
            }
        }
        if (holding == Shot.TUG && views.isEmpty()) holding = null;
    }

    /** Whether shots must not start now (a fight state where a shot would only get in the way). */
    boolean blocked() {
        return e.fight.state() == EncounterState.PREPARING;
    }

    void release(UUID id) {
        View v = views.remove(id);
        if (v == null) {
            return;
        }
        v.releasing = true;
        v.flight.cancel();
        Player p = Bukkit.getPlayer(id);
        try {
            if (p != null) {
                Location back = e.ship.active() ? e.ship.carried(v.origin) : v.origin.clone();
                restore(p, back.add(0, 0.05, 0), v.mode);
            }
        } catch (RuntimeException ex) {
            // Leave the persistent marker intact so the next join can retry the return.
            e.mgr.log().warn("보스 카메라 실패 ({}): {}", id, String.valueOf(ex.getMessage()));
        } finally {
            v.camera.remove();
            if (v.standIn != null) v.standIn.remove();
        }
    }

    void releaseAll() {
        for (UUID id : List.copyOf(views.keySet())) {
            release(id);
        }
        holding = null;
    }

    /** The stand-in spot of a watching player (where the deck sees them), else null. */
    @Nullable Location standIn(UUID id) {
        View v = views.get(id);
        if (v == null || v.standIn == null) {
            return null;
        }
        return v.standIn.getLocation();
    }

    /** Whether a stop-spectating request for this player is the camera letting go. */
    boolean letsGo(UUID id) {
        View v = views.get(id);
        return v == null || v.releasing;
    }

    // ------------------------------------------------------------------ Restore

    private static void restore(Player p, Location origin, GameMode mode) {
        if (p.getGameMode() == GameMode.SPECTATOR) p.setSpectatorTarget(null);
        p.setGameMode(mode);
        if (p.getGameMode() == mode && p.teleport(origin)) {
            p.getPersistentDataContainer().remove(RESTORE);
        }
    }

    /** Join after a crash mid-shot: back to where the shot found them. */
    static void restoreMarker(Player p) {
        String raw = p.getPersistentDataContainer().get(RESTORE, PersistentDataType.STRING);
        if (raw == null) {
            return;
        }
        List<String> s = com.google.common.base.Splitter.on(';').splitToList(raw);
        try {
            World w = Bukkit.getWorld(s.get(0));
            GameMode mode = GameMode.valueOf(s.get(6));
            Location at =
                    w == null
                            ? BossItems.loc(p)
                            : new Location(
                                    w,
                                    Double.parseDouble(s.get(1)),
                                    Double.parseDouble(s.get(2)),
                                    Double.parseDouble(s.get(3)),
                                    Float.parseFloat(s.get(4)),
                                    Float.parseFloat(s.get(5)));
            restore(p, at, mode);
        } catch (RuntimeException ex) {
            p.getPersistentDataContainer().remove(RESTORE);
            if (p.getGameMode() == GameMode.SPECTATOR) {
                p.setGameMode(GameMode.SURVIVAL);
            }
        }
    }

    private static String encode(Location l, GameMode mode) {
        return String.join(
                ";",
                l.getWorld().getName(),
                String.valueOf(l.getX()),
                String.valueOf(l.getY()),
                String.valueOf(l.getZ()),
                String.valueOf(l.getYaw()),
                String.valueOf(l.getPitch()),
                mode.name());
    }

    private static void look(Location from, Location target) {
        Vector d = target.toVector().subtract(from.toVector());
        if (d.lengthSquared() > 1e-6) {
            from.setDirection(d);
        }
    }
}
