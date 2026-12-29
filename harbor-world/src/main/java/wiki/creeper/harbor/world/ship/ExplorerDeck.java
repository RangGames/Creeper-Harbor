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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
    // Use an exactly representable scale and height on both sides of the network.
    static final double SIZE = 1.5625;
    static final List<Double> ACROSS = List.of(-0.75, 0.75);
    static final List<Double> ALONG = List.of(-1.25, 0.0, 1.25);

    // A vanilla boat also collides with pushable entities. Its own floor must be neither
    // pushable nor a solid entity to the boat. Mounted clients never receive the floor.
    private static final class Surface extends Shulker {
        Surface(ServerLevel world) {
            super(EntityTypes.SHULKER, world);
        }

        @Override
        protected AABB makeBoundingBox(Vec3 position) {
            // Allow for position packet rounding when crossing a seam on the client.
            return super.makeBoundingBox(position).contract(0, 1.0 / 512, 0);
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

    boolean aboard(Player player) {
        Pose pose = previous;
        return pose != null
                && !tiles.isEmpty()
                && !player.isInsideVehicle()
                && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && pose.supports(player.getX(), player.getY(), player.getZ());
    }

    boolean owns(org.bukkit.entity.Entity clicked) {
        for (Tile tile : tiles) {
            if (tile.floor().equals(clicked) || tile.base().equals(clicked)) return true;
        }
        return false;
    }

    void hideFrom(Player player) {
        if (viewers.remove(player.getUniqueId())) {
            for (Tile tile : tiles) player.hideEntity(plugin, tile.floor());
        }
    }

    static double level(double visualY, double boatTop) {
        // Leave the top of the real helm exposed even at low tide.
        return Math.floor(16 * Math.min(visualY, boatTop - 0.015625)) / 16;
    }

    static boolean travelling(Pose old, Pose next) {
        return Math.hypot(next.x() - old.x(), next.z() - old.z()) >= 0.003
                || Math.abs(Math.IEEEremainder(next.yaw() - old.yaw(), Math.PI * 2)) >= 0.002;
    }

    // A newly launched raft can settle one model pixel higher. Keep the collision
    // surface at the same height when horizontal movement starts, too: raising it
    // through the player's feet causes the client to fall through all six tiles.
    static Pose stablePose(Pose old, Pose next) {
        if (Math.abs(next.y() - old.y()) > 1.0 / 16) return next;
        return travelling(old, next) ? new Pose(next.x(), old.y(), next.z(), next.yaw()) : old;
    }

    static boolean standing(boolean grounded, double height, double velocity) {
        // A server-side carry can clear onGround until the next client movement packet.
        // Accept only a stationary foot at the tile top, accounting for the contracted
        // collision box. Do not follow jumpers, falling players, or walkers off the edge.
        return grounded || (Math.abs(height) <= 1.0 / 256 && velocity <= 0 && velocity >= -0.08);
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
                            // Interpolating the invisible collision carrier leaves the client
                            // one pose behind when a passenger is moved on the same tick.
                            d.setTeleportDuration(0);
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
        double top =
                level(WorldKit.loc(rig.root()).getY() + a.lift, a.boat.getBoundingBox().getMaxY());
        // The visual rig leads turns to offset display interpolation. That lead
        // would fling a standing player forward and back on a delayed helm packet.
        Pose pose = new Pose(at.getX(), top, at.getZ(), Math.toRadians(at.getYaw()));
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
        boolean travel = old != null && travelling(old, pose);
        if (old != null) pose = stablePose(old, pose);
        boolean moved = old != null && !old.equals(pose);
        for (Tile tile : tiles) {
            if (!tile.valid()
                    || (moved
                            && !tile.base()
                                    .teleport(
                                            new Location(
                                                    world,
                                                    pose.worldX(tile.side(), tile.forward()),
                                                    pose.y() - SIZE,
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
            } else if (old != null
                    && travel
                    && !p.isFlying()
                    && !p.isGliding()
                    && !p.isSwimming()) {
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
        if (!standing(handle.onGround(), from.getY() - old.y(), handle.getDeltaMovement().y)) {
            return;
        }
        double side = old.side(x, z), forward = old.forward(x, z);
        double dx = next.worldX(side, forward) - x, dz = next.worldZ(side, forward) - z;
        // Clear only the accumulated falling velocity of a player standing on
        // the deck. Jumping and walking off the deck must still work.
        double dy = 0;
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
                TeleportFlag.Relative.VELOCITY_Z,
                TeleportFlag.Relative.VELOCITY_ROTATION);
    }
}
