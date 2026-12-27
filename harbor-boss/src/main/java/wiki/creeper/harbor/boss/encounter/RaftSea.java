package wiki.creeper.harbor.boss.encounter;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossService.StartResult;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.instance.InstanceWorld;
import wiki.creeper.harbor.boss.logic.RaftCells;

/** Separate from both the main sea and raid cells. Never build a raft at a quest waypoint. */
final class RaftSea {
    static final String NAME = "harbor_raft";
    private static final NamespacedKey BACK = new NamespacedKey("harbor", "raft_return");

    private RaftSea() {}

    static boolean matches(BossDef def) {
        return def.id().id().path().equals("boss/swamp_catfish");
    }

    /** A party snapshot contains remote members that a local player lookup cannot see. */
    static @Nullable StartResult checkCrew(
            UUID leader, List<UUID> expected, List<UUID> local, int minimum, int maximum) {
        if (expected.size() < minimum || expected.size() > maximum) return StartResult.PARTY_SIZE;
        if (!expected.contains(leader)
                || new HashSet<>(expected).size() != expected.size()
                || !expected.equals(local)) return StartResult.OUT_OF_RANGE;
        return null;
    }

    static boolean inside(Location at) {
        World w = at.getWorld();
        return w != null && NAME.equals(w.getName());
    }

    static Location center(World sea, int slot) {
        return new Location(sea, RaftCells.x(slot), InstanceWorld.SURFACE + 1, RaftCells.z());
    }

    static boolean allowed(@Nullable Encounter e, Location to) {
        return !inside(to)
                || (e != null
                        && !e.finished()
                        && e.catfish.enabled()
                        && e.world.equals(to.getWorld())
                        && RaftCells.contains(e.slot, to.getX(), to.getZ()));
    }

    static void remember(Player p) {
        Location a = BossItems.loc(p);
        if (inside(a)) return;
        String saved =
                p.getWorld().getUID()
                        + ";"
                        + a.getX()
                        + ";"
                        + a.getY()
                        + ";"
                        + a.getZ()
                        + ";"
                        + a.getYaw()
                        + ";"
                        + a.getPitch();
        p.getPersistentDataContainer().set(BACK, PersistentDataType.STRING, saved);
    }

    static boolean restore(EncounterManager mgr, Player p) {
        var raw = p.getPersistentDataContainer().get(BACK, PersistentDataType.STRING);
        if (!inside(BossItems.loc(p))) {
            if (raw != null) p.getPersistentDataContainer().remove(BACK);
            return false;
        }
        var fallback =
                mgr.items()
                        .world("harbor_main")
                        .orElseGet(() -> Bukkit.getWorlds().getFirst())
                        .getSpawnLocation();
        var origin = destination(raw, fallback);
        returnSafely(mgr, p, raw, origin, fallback, 0);
        return true;
    }

    private static Location destination(@Nullable String raw, Location fallback) {
        if (raw == null) return fallback;
        try {
            String[] fields = raw.split(";", -1);
            if (fields.length != 6) return fallback;
            World w = Bukkit.getWorld(UUID.fromString(fields[0]));
            if (w == null || NAME.equals(w.getName())) return fallback;
            Location origin =
                    new Location(
                            w,
                            Double.parseDouble(fields[1]),
                            Double.parseDouble(fields[2]),
                            Double.parseDouble(fields[3]),
                            Float.parseFloat(fields[4]),
                            Float.parseFloat(fields[5]));
            origin.checkFinite();
            return w.getWorldBorder().isInside(origin) ? origin : fallback;
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static boolean pending(EncounterManager mgr, Player p, @Nullable String raw) {
        return p.isOnline()
                && inside(BossItems.loc(p))
                && !mgr.inEncounter(p.getUniqueId())
                && java.util.Objects.equals(
                        raw, p.getPersistentDataContainer().get(BACK, PersistentDataType.STRING));
    }

    private static void returnSafely(
            EncounterManager mgr,
            Player p,
            @Nullable String raw,
            Location origin,
            Location fallback,
            int attempt) {
        if (!pending(mgr, p, raw)) return;
        if (land(p, origin)) return;
        if (!mgr.plugin().isEnabled()) {
            land(p, fallback);
            return;
        }
        // The original chunk may have unloaded during the fight. Never pull a new party
        // backwards if an old chunk completion arrives after a rejoin or another departure.
        var _ =
                origin.getWorld()
                        .getChunkAtAsync(origin)
                        .orTimeout(10, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (chunk, error) -> {
                                    if (!pending(mgr, p, raw)) return;
                                    if (error == null && chunk != null && land(p, origin)) return;
                                    if (attempt < 2) {
                                        var _ =
                                                mgr.tasks()
                                                        .later(
                                                                10,
                                                                () ->
                                                                        returnSafely(
                                                                                mgr,
                                                                                p,
                                                                                raw,
                                                                                attempt == 0
                                                                                        ? origin
                                                                                        : fallback,
                                                                                fallback,
                                                                                attempt + 1));
                                    } else {
                                        mgr.log()
                                                .warn(
                                                        "그놈 전장 귀환 실패 · 다음 접속 때 재시도합니다 · {}",
                                                        p.getUniqueId());
                                        mgr.api().messages().send(p, "boss.instance.move_failed");
                                    }
                                },
                                mgr.tasks().main());
    }

    private static boolean land(Player p, Location origin) {
        if (p.isDead()) return false;
        var safe = ReturnLanding.near(origin);
        if (safe.isEmpty()) return false;
        var to = safe.get();
        if (p.isInsideVehicle()) p.leaveVehicle();
        if (!p.teleport(to)
                || !p.getWorld().equals(to.getWorld())
                || BossItems.loc(p).distanceSquared(to) >= 1) return false;
        p.setFallDistance(0);
        p.getPersistentDataContainer().remove(BACK);
        return true;
    }
}
