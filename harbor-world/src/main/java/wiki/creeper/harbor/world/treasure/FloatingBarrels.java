package wiki.creeper.harbor.world.treasure;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.RegionService;
import wiki.creeper.harbor.world.content.TreasureTable;

/** Shared offshore loot. Only sample already loaded water, and never place a container block. */
final class FloatingBarrels {
    static final int STEP = 4;

    record Barrel(
            UUID uid,
            RegionId region,
            Location at,
            BlockDisplay model,
            Interaction hit,
            long expires,
            double phase) {
        void remove() {
            model.remove();
            hit.remove();
        }
    }

    private final WorldKit kit;
    private final RegionService regions;
    private final Map<RegionId, Barrel> active = new HashMap<>();
    private final Map<RegionId, Long> next = new HashMap<>();
    private final java.util.Set<UUID> pending = new java.util.HashSet<>();
    private long ticks;

    FloatingBarrels(WorldKit kit, RegionService regions) {
        this.kit = kit;
        this.regions = regions;
    }

    private double number(String key, double fallback) {
        return kit.api()
                .content()
                .snapshot()
                .single(Balance.TYPE)
                .number("world.treasure.floating." + key, fallback);
    }

    void tick() {
        ticks += STEP;
        double interval = number("interval_seconds", 180);
        if (interval <= 0) {
            clear();
            return;
        }
        double tilt = Math.toRadians(number("tilt_degrees", 26));
        double bob = number("bob", 0.12);
        var it = active.values().iterator();
        while (it.hasNext()) {
            Barrel b = it.next();
            if (pending.contains(b.uid())) continue;
            if (ticks >= b.expires()
                    || !b.model().isValid()
                    || !b.hit().isValid()
                    || (ticks % 20 == 0 && !stillWater(b.at()))) {
                b.remove();
                it.remove();
                continue;
            }
            b.model().setInterpolationDelay(0);
            b.model().setTransformation(pose(ticks, b.phase(), tilt, bob));
            if (ticks % 40 == 0) {
                b.model()
                        .getWorld()
                        .spawnParticle(
                                Particle.END_ROD,
                                b.at().clone().add(0, 0.85, 0),
                                2,
                                0.22,
                                0.08,
                                0.22,
                                0.012);
            }
        }
        if ((ticks - STEP) % 100 != 0) return;
        var players = new java.util.ArrayList<>(Bukkit.getOnlinePlayers());
        java.util.Collections.shuffle(players);
        for (Player p : players) {
            if (p.getGameMode() == GameMode.SPECTATOR || p.isDead()) continue;
            var id = regions.current(p.getUniqueId()).orElse(null);
            if (id == null || active.containsKey(id) || next.getOrDefault(id, 0L) > ticks) continue;
            if (kit.api()
                    .content()
                    .snapshot()
                    .single(TreasureTable.TYPE)
                    .tier("floating", id)
                    .isEmpty()) continue;
            next.put(id, ticks + 100);
            Location at = sample(p, id);
            if (at == null) continue;
            active.put(id, spawn(p.getWorld(), id, at, tilt, bob));
            next.put(id, ticks + (long) (interval * 20));
        }
    }

    private @Nullable Location sample(Player p, RegionId id) {
        var random = ThreadLocalRandom.current();
        var from = WorldKit.loc(p);
        World w = p.getWorld();
        double near = Math.max(2, number("near", 18));
        double far = Math.max(near + 1, number("far", 40));
        for (int attempt = 0; attempt < 12; attempt++) {
            double angle =
                    Math.toRadians(from.getYaw())
                            + random.nextDouble(-1, 1) * (attempt < 6 ? 0.75 : Math.PI);
            double distance = random.nextDouble(near, far);
            int x = (int) Math.floor(from.getX() - Math.sin(angle) * distance);
            int z = (int) Math.floor(from.getZ() + Math.cos(angle) * distance);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = w.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE);
            if (y <= w.getMinHeight()
                    || y + 2 >= w.getMaxHeight()
                    || Math.abs(from.getY() - y) > 12) continue;
            var at = new Location(w, x + 0.5, y + 0.89, z + 0.5);
            if (!w.getWorldBorder().isInside(at)
                    || !stillWater(at)
                    || !regions.regionAt(at).map(r -> r.id().equals(id)).orElse(false)) continue;
            if (open(w, x, y, z)) return at;
        }
        return null;
    }

    private static boolean open(World world, int x, int y, int z) {
        for (int i = x - 1; i <= x + 1; i++) {
            for (int j = z - 1; j <= z + 1; j++) {
                if (!world.isChunkLoaded(i >> 4, j >> 4)
                        || world.getBlockAt(i, y, j).getType() != Material.WATER
                        || world.getBlockAt(i, y - 1, j).getType() != Material.WATER
                        || !world.getBlockAt(i, y + 1, j).isEmpty()
                        || !world.getBlockAt(i, y + 2, j).isEmpty()) return false;
            }
        }
        return true;
    }

    private static boolean stillWater(Location at) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
        var block = at.getBlock();
        return block.getType() == Material.WATER
                && block.getBlockData() instanceof Levelled level
                && level.getLevel() == 0
                && block.getRelative(BlockFace.UP).isEmpty();
    }

    private Barrel spawn(World world, RegionId id, Location at, double tilt, double bob) {
        double phase = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
        var model =
                world.spawn(
                        at,
                        BlockDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            var data = (Directional) Material.BARREL.createBlockData();
                            data.setFacing(BlockFace.UP);
                            d.setBlock(data);
                            d.setInterpolationDuration(STEP);
                            d.setTransformation(pose(ticks, phase, tilt, bob));
                        });
        var hit =
                world.spawn(
                        at.clone().subtract(0, 0.48, 0),
                        Interaction.class,
                        h -> {
                            h.setPersistent(false);
                            h.setInteractionWidth(1.4f);
                            h.setInteractionHeight(1.5f);
                            h.setResponsive(true);
                        });
        return new Barrel(
                hit.getUniqueId(),
                id,
                at,
                model,
                hit,
                ticks + (long) (20 * Math.max(1, number("lifetime_seconds", 300))),
                phase);
    }

    // Rotate about the block centre, with independent heave and roll periods.
    static Transformation pose(long ticks, double phase, double tilt, double bob) {
        double wave = ticks * (2 * Math.PI / 68) + phase;
        var rotation =
                new Quaternionf()
                        .rotateY((float) phase)
                        .rotateZ((float) (tilt + 0.085 * Math.sin(wave + 0.6)))
                        .rotateX((float) (0.065 * Math.sin(ticks * 0.071 + phase)));
        var offset =
                rotation.transform(new Vector3f(-0.5f))
                        .add(0, (float) (0.12 + bob * Math.sin(wave)), 0);
        return new Transformation(offset, rotation, new Vector3f(1), new Quaternionf());
    }

    @Nullable Barrel find(Entity target) {
        if (target instanceof Interaction) {
            for (var b : active.values()) if (b.uid().equals(target.getUniqueId())) return b;
        }
        return null;
    }

    @Nullable Barrel hooked(Player p, org.bukkit.entity.FishHook hook) {
        for (var b : active.values()) {
            if (!b.at().getWorld().equals(p.getWorld())) continue;
            if (b.hit().equals(hook.getHookedEntity())
                    || (hook.getHookedEntity() == null
                            && hook.getLocation().distanceSquared(b.at()) <= 2.25)) return b;
        }
        return null;
    }

    boolean reserve(Player p, Barrel b, boolean rod) {
        double radius = rod ? 32 : kit.balance().treasureClaimRadius();
        return !p.isDead()
                && p.getGameMode() != GameMode.SPECTATOR
                && p.getWorld().equals(b.at().getWorld())
                && WorldKit.loc(p).distanceSquared(b.at()) <= radius * radius
                && regions.current(p.getUniqueId()).filter(b.region()::equals).isPresent()
                && b.model().isValid()
                && stillWater(b.at())
                && pending.add(b.uid());
    }

    void finish(UUID uid, boolean consumed) {
        if (!pending.remove(uid) || !consumed) return;
        active.values()
                .removeIf(
                        b -> {
                            if (!uid.equals(b.uid())) return false;
                            b.remove();
                            return true;
                        });
    }

    void clear() {
        active.values().forEach(Barrel::remove);
        active.clear();
        pending.clear();
        next.clear();
    }
}
