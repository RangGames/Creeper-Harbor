package wiki.creeper.harbor.world.ship;

import io.papermc.paper.entity.TeleportFlag;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Shulker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;

/** Walkable main deck for the 48 by 64 pixel explorer. All state belongs to one launch. */
final class ExplorerDeck {
    static final double SIZE = 1.54;
    static final List<Double> ACROSS = List.of(-0.75, 0.75);
    static final List<Double> ALONG = List.of(-1.25, 0.0, 1.25);

    // A vanilla boat also collides with pushable entities. Its own floor must be neither
    // pushable nor a solid entity to the boat. Mounted clients never receive the floor.
    private static final class Surface extends Shulker {
        Surface(ServerLevel world) {
            super(EntityTypes.SHULKER, world);
        }

        @Override
        public boolean canBeCollidedWith(@Nullable Entity other) {
            return other instanceof net.minecraft.world.entity.player.Player
                    && !other.isPassenger()
                    && isAlive();
        }

        @Override
        public boolean isPushable() {
            return false;
        }

        @Override
        public boolean isPickable() {
            return false;
        }

        @Override
        public boolean canBeHitByProjectile() {
            return false;
        }

        @Override
        protected boolean teleportSomewhere() {
            return false;
        }
    }

    record Pose(double x, double y, double z, double yaw) {
        double worldX(double side, double forward) {
            return x + side * Math.cos(yaw) - forward * Math.sin(yaw);
        }

        double worldZ(double side, double forward) {
            return z + side * Math.sin(yaw) + forward * Math.cos(yaw);
        }

        double side(double px, double pz) {
            return (px - x) * Math.cos(yaw) + (pz - z) * Math.sin(yaw);
        }

        double forward(double px, double pz) {
            return (pz - z) * Math.cos(yaw) - (px - x) * Math.sin(yaw);
        }

        boolean supports(double px, double py, double pz) {
            return py >= y - 0.12
                    && py <= y + 0.32
                    && Math.abs(side(px, pz)) <= 1.56
                    && Math.abs(forward(px, pz)) <= 2.06;
        }
    }

    private record Tile(
            ItemDisplay base, org.bukkit.entity.Shulker floor, double side, double forward) {
        void remove() {
            floor.remove();
            base.remove();
        }

        boolean valid() {
            return base.isValid() && floor.isValid() && base.equals(floor.getVehicle());
        }
    }

    private final Plugin plugin;
    private final List<Tile> tiles = new ArrayList<>();
    private final Set<UUID> viewers = new HashSet<>();
    private @Nullable Pose previous;
    private int retry;

    ExplorerDeck(Plugin plugin) {
        this.plugin = plugin;
    }

    void clear() {
        for (Tile tile : tiles) tile.remove();
        tiles.clear();
        viewers.clear();
        previous = null;
    }

    private boolean spawn(CraftWorld world, Pose pose, double side, double forward) {
        Location point =
                new Location(
                        world,
                        pose.worldX(side, forward),
                        pose.y() - SIZE,
                        pose.worldZ(side, forward));
        Surface surface = new Surface(world.getHandle());
        ItemDisplay carrier =
                world.spawn(
                        point,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setGravity(false);
                            d.setTeleportDuration(1);
                        });
        boolean mounted = false;
        try {
            surface.snapTo(point.getX(), point.getY(), point.getZ(), 0, 0);
            org.bukkit.entity.Shulker floor = (org.bukkit.entity.Shulker) surface.getBukkitEntity();
            floor.addScoreboardTag("harbor_explorer_deck");
            floor.setVisibleByDefault(false);
            floor.setPersistent(false);
            surface.setPersistenceRequired();
            floor.setSilent(true);
            floor.setAI(false);
            floor.setInvulnerable(true);
            floor.setGravity(false);
            floor.setInvisible(true);
            floor.setPeek(0);
            var scale = floor.getAttribute(Attribute.SCALE);
            if (scale == null) return false;
            scale.setBaseValue(SIZE);
            if (!world.getHandle().addFreshEntity(surface, CreatureSpawnEvent.SpawnReason.CUSTOM)
                    || !carrier.addPassenger(floor)) return false;
            tiles.add(new Tile(carrier, floor, side, forward));
            mounted = true;
            return true;
        } finally {
            if (!mounted) {
                surface.discard();
                carrier.remove();
            }
        }
    }

    void tick(Afloat a, Location at) {
        if (a.ticks < retry) return;
        try {
            update(a, at);
        } catch (RuntimeException | LinkageError ex) {
            clear();
            retry = Integer.MAX_VALUE;
            plugin.getLogger()
                    .log(
                            java.util.logging.Level.WARNING,
                            "Explorer deck disabled for this launch",
                            ex);
        }
    }

    private void update(Afloat a, Location at) {
        var rig = a.rig;
        if (rig == null || !rig.isValid() || !Double.isFinite(a.lift)) {
            if (!tiles.isEmpty()) clear();
            return;
        }
        CraftWorld world = (CraftWorld) a.boat.getWorld();
        double top = WorldKit.loc(rig.root()).getY() + a.lift;
        Pose pose = new Pose(at.getX(), top, at.getZ(), Math.toRadians(rig.yaw()));
        Pose old = previous;
        if (old != null
                && (Math.hypot(pose.x() - old.x(), pose.z() - old.z()) > 3
                        || Math.abs(top - old.y()) > 1
                        || !tiles.getFirst().base().getWorld().equals(world))) {
            clear();
            old = null;
        }
        var nearby = world.getNearbyPlayers(at, 7);
        if (nearby.isEmpty()) {
            if (old != null) clear();
            return;
        }
        for (double side : ACROSS)
            for (double forward : ALONG) {
                int cx = ((int) Math.floor(pose.worldX(side, forward))) >> 4;
                int cz = ((int) Math.floor(pose.worldZ(side, forward))) >> 4;
                if (!world.isChunkLoaded(cx, cz)) {
                    clear();
                    return;
                }
            }
        if (tiles.isEmpty()) {
            for (double side : ACROSS)
                for (double forward : ALONG) {
                    if (!spawn(world, pose, side, forward)) {
                        clear();
                        retry = a.ticks + 100;
                        return;
                    }
                }
        }
        boolean moved = old != null && !old.equals(pose);
        for (Tile tile : tiles) {
            if (!tile.valid()
                    || (moved
                            && !tile.base()
                                    .teleport(
                                            new Location(
                                                    world,
                                                    pose.worldX(tile.side(), tile.forward()),
                                                    top - SIZE,
                                                    pose.worldZ(tile.side(), tile.forward()))))) {
                clear();
                return;
            }
        }
        previous = pose;
        Set<UUID> active = new HashSet<>();
        for (Player p : nearby) {
            if (p.isInsideVehicle() || p.getGameMode() == GameMode.SPECTATOR || p.isDead())
                continue;
            active.add(p.getUniqueId());
            if (viewers.add(p.getUniqueId())) {
                for (Tile tile : tiles) p.showEntity(plugin, tile.floor());
            } else if (old != null && moved && !p.isFlying() && !p.isGliding() && !p.isSwimming()) {
                carry(p, old, pose);
            }
        }
        viewers.removeIf(
                id -> {
                    if (active.contains(id)) return false;
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) for (Tile tile : tiles) p.hideEntity(plugin, tile.floor());
                    return true;
                });
    }

    private static void carry(Player p, Pose old, Pose next) {
        Location from = WorldKit.loc(p);
        double x = from.getX(), z = from.getZ();
        if (!old.supports(x, from.getY(), z)) return;
        var handle = ((CraftPlayer) p).getHandle();
        if (!handle.onGround()) return;
        double side = old.side(x, z), forward = old.forward(x, z);
        double dx = next.worldX(side, forward) - x, dz = next.worldZ(side, forward) - z;
        double dy = next.y() - old.y();
        double turn = Math.IEEEremainder(next.yaw() - old.yaw(), Math.PI * 2);
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) + Math.abs(turn) < 0.0001) return;
        Location to = from.clone().add(dx, dy, dz);
        // Do not take someone standing on a pier or move a walker through solid blocks.
        var box = handle.getBoundingBox();
        if (!handle.level().noBlockCollision(handle, box.move(0, -0.06, 0))
                || !handle.level().noBlockCollision(handle, box.expandTowards(dx, dy, dz))) return;
        to.setYaw(from.getYaw() + (float) Math.toDegrees(turn));
        p.teleport(
                to,
                TeleportFlag.Relative.VELOCITY_X,
                TeleportFlag.Relative.VELOCITY_Y,
                TeleportFlag.Relative.VELOCITY_Z,
                TeleportFlag.Relative.VELOCITY_ROTATION);
    }
}
