package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Back decorations and balloons (cosmetic backpack / balloon, proposed; the HMCCosmetics slots of
 * the same names rebuilt on plain display entities). A backpack is an item display kept behind the
 * player's body every tick; a balloon is an item display that eases toward a point over the
 * player's right shoulder and bobs, tied to the player's hand by a thin stretched block display.
 * Displays are not passengers (passengers would block teleports) and not persistent. Hidden while
 * the pet hide conditions hold, in spectator mode or while invisible. Main thread only.
 */
public final class AccessoryManager implements Listener {

    private static final double STRING_WIDTH = 0.025;

    private static final class Worn {
        @Nullable HarborId backpackId;

        /** Client-only backpack riding the wearer, and who has been sent it. */
        @Nullable RiderDisplay backpack;

        final Set<UUID> backpackViewers = new HashSet<>();

        /** The wearer's own copy (its own transformation: hidden while they turn fast). */
        @Nullable RiderDisplay backpackOwn;

        boolean ownShown;
        float lastHead;
        long spinUntil;
        @Nullable UUID wearer;

        @Nullable HarborId balloonId;
        @Nullable ItemDisplay balloon;
        @Nullable BlockDisplay string;
        @Nullable Vector balloonPos;

        /** Body yaw as a client draws it for this player (see {@link #trackBody}). */
        float body;

        double lastX;
        double lastZ;

        boolean tracked;

        /** Balloon and string entity IDs hidden from the wearer (self-only hide, proposed). */
        final Set<UUID> hiddenFromWearer = new HashSet<>();
    }

    /*
     * Player model geometry (vanilla, blocks): neck height standing, crouching and lying (swimming
     * or gliding, measured along the body from the hitbox center), and the crouch forward tilt.
     */
    private static final double NECK_STANDING = 1.40;
    private static final double NECK_CROUCHING = 1.20;
    private static final double NECK_LYING = 0.45;
    private static final double LYING_FORWARD = 0.40;
    private static final double CROUCH_TILT = Math.toDegrees(0.5);

    /**
     * Head turn speed (degrees per tick) above which the wearer's own backpack hides for a moment.
     */
    private static final float SPIN_DEGREES_PER_TICK = 12f;

    private static final long SPIN_HIDE_TICKS = 8;

    /** Balloon lean: radians per block of drift in one tick, and the most it leans. */
    private static final double BALLOON_LEAN_PER_BLOCK = 4.0;

    private static final double MAX_BALLOON_LEAN = 0.5;

    /** How far the head may turn away from the body before the body follows (vanilla). */
    private static final float MAX_HEAD_TURN = 50f;

    private final Plugin plugin;
    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, Worn> worn = new HashMap<>();
    private long tick;

    public AccessoryManager(Plugin plugin, ShopRuntime rt, CosmeticManager cosmetics) {
        this.plugin = plugin;
        this.rt = rt;
        this.cosmetics = cosmetics;
    }

    public void start() {
        var _ = rt.tasks().timer(20, 1, this::tick);
    }

    public void stop() {
        worn.values().forEach(AccessoryManager::clear);
        worn.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Worn w = worn.remove(event.getPlayer().getUniqueId());
        if (w != null) {
            clear(w);
        }
    }

    private void tick() {
        tick++;
        ShopSettings.Accessory cfg = rt.settings().accessory();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Worn w = worn.computeIfAbsent(player.getUniqueId(), k -> new Worn());
            w.wearer = player.getUniqueId();
            trackBody(player, w);
            float head = where(player).getYaw();
            if (Math.abs(wrap(head - w.lastHead)) > SPIN_DEGREES_PER_TICK) {
                w.spinUntil = tick + SPIN_HIDE_TICKS;
            }
            w.lastHead = head;
            boolean hidden =
                    player.getGameMode() == GameMode.SPECTATOR
                            || player.isInvisible()
                            || player.isDead()
                            || cosmetics.suppressed(player);
            updateBackpack(
                    player,
                    w,
                    hidden ? null : equipped(player, CosmeticDef.Category.BACKPACK),
                    cfg);
            updateBalloon(
                    player, w, hidden ? null : equipped(player, CosmeticDef.Category.BALLOON), cfg);
            hideBalloonFromWearer(player, w, cosmetics.hiddenFromSelf(player.getUniqueId()));
        }
    }

    private @Nullable CosmeticDef equipped(Player player, CosmeticDef.Category slot) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).filter(d -> d.model() != null).orElse(null);
    }

    /**
     * The balloon is a real entity everyone sees; with a self-only hide the wearer's client is told
     * to hide it (and the string).
     */
    private void hideBalloonFromWearer(Player player, Worn w, boolean hide) {
        Set<UUID> current = new HashSet<>();
        for (Entity e : new Entity[] {w.balloon, w.string}) {
            if (e == null) {
                continue;
            }
            current.add(e.getUniqueId());
            if (hide && w.hiddenFromWearer.add(e.getUniqueId())) {
                player.hideEntity(plugin, e);
            } else if (!hide && w.hiddenFromWearer.remove(e.getUniqueId())) {
                player.showEntity(plugin, e);
            }
        }
        w.hiddenFromWearer.retainAll(current);
    }

    // ------------------------------------------------------------------ backpack

    private void updateBackpack(
            Player player, Worn w, @Nullable CosmeticDef def, ShopSettings.Accessory cfg) {
        Pose pose = player.getPose();
        if (pose == Pose.SLEEPING || pose == Pose.DYING) {
            def = null;
        }
        HarborId id = def == null ? null : def.id();
        if (!Objects.equals(id, w.backpackId)) {
            dropBackpack(w);
            w.backpackId = id;
        }
        if (def == null) {
            return;
        }
        RiderDisplay rider = w.backpack;
        if (rider == null) {
            ItemStack stack = new ItemStack(Material.PAPER);
            ItemModels.apply(stack, def.model());
            rider = new RiderDisplay(where(player), stack, cfg.followTicks());
            w.backpack = rider;
        }
        // Everyone tracking the wearer sees the shared copy
        Set<UUID> want = new HashSet<>();
        List<Player> viewers = new ArrayList<>(player.getTrackedBy());
        viewers.remove(player);
        for (Player viewer : viewers) {
            want.add(viewer.getUniqueId());
            if (w.backpackViewers.add(viewer.getUniqueId())) {
                rider.show(viewer, player);
            }
        }
        w.backpackViewers.retainAll(want);
        Transformation shape = backpackShape(player, w, pose, cfg);
        rider.transform(shape);
        rider.flush(viewers);
        updateOwnBackpack(player, w, def, shape, cfg);
    }

    /**
     * The wearer's own copy. Their client turns their body at once while the server learns the head
     * turn a ping later, so on a fast turn the backpack would sweep through first-person view; it
     * shrinks away while the head turns fast and comes back once it settles.
     */
    private void updateOwnBackpack(
            Player player,
            Worn w,
            CosmeticDef def,
            Transformation shape,
            ShopSettings.Accessory cfg) {
        if (!cfg.showOwnBackpack() || cosmetics.hiddenFromSelf(player.getUniqueId())) {
            RiderDisplay own = w.backpackOwn;
            if (own != null && w.ownShown) {
                own.hide(player);
            }
            w.backpackOwn = null;
            w.ownShown = false;
            return;
        }
        RiderDisplay own = w.backpackOwn;
        if (own == null) {
            ItemStack stack = new ItemStack(Material.PAPER);
            ItemModels.apply(stack, def.model());
            own = new RiderDisplay(where(player), stack, 1);
            w.backpackOwn = own;
            w.ownShown = false;
        }
        if (!w.ownShown) {
            own.show(player, player);
            w.ownShown = true;
        }
        boolean spinning = tick < w.spinUntil;
        own.transform(
                spinning
                        ? new Transformation(
                                shape.getTranslation(),
                                shape.getLeftRotation(),
                                new Vector3f(),
                                shape.getRightRotation())
                        : shape);
        own.flush(List.of(player));
    }

    /** Removes the client-only backpack from everyone who was sent it. */
    private static void dropBackpack(Worn w) {
        RiderDisplay rider = w.backpack;
        if (rider != null) {
            for (UUID uuid : w.backpackViewers) {
                Player viewer = Bukkit.getPlayer(uuid);
                if (viewer != null) {
                    rider.hide(viewer);
                }
            }
        }
        w.backpack = null;
        w.backpackViewers.clear();
        RiderDisplay own = w.backpackOwn;
        if (own != null && w.ownShown) {
            UUID wearer = w.wearer;
            Player p = wearer == null ? null : Bukkit.getPlayer(wearer);
            if (p != null) {
                own.hide(p);
            }
        }
        w.backpackOwn = null;
        w.ownShown = false;
    }

    /**
     * The backpack's transformation, measured from where clients seat a passenger on the player
     * (the top of their hitbox for the current pose), in world axes since the display's own
     * rotation stays 0.
     */
    private static Transformation backpackShape(
            Player player, Worn w, Pose pose, ShopSettings.Accessory cfg) {
        Location at = backpackAt(player, w, pose, cfg);
        Location seat = where(player).add(0, player.getHeight(), 0);
        Quaternionf turn =
                new Quaternionf()
                        .rotationYXZ(
                                (float) Math.toRadians(-at.getYaw()),
                                (float) Math.toRadians(at.getPitch()),
                                0f);
        return new Transformation(
                new Vector3f(
                        (float) (at.getX() - seat.getX()),
                        (float) (at.getY() - seat.getY()),
                        (float) (at.getZ() - seat.getZ())),
                turn,
                new Vector3f(1, 1, 1),
                new Quaternionf());
    }

    /** A viewer (re)started tracking someone: send them the backpack again. */
    @EventHandler
    public void onTrack(PlayerTrackEntityEvent event) {
        Worn w = worn.get(event.getEntity().getUniqueId());
        if (w != null) {
            w.backpackViewers.remove(event.getPlayer().getUniqueId());
        }
    }

    /** The wearer's own client dropped everything (world change, respawn). */
    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        Worn w = worn.get(event.getPlayer().getUniqueId());
        if (w != null) {
            w.ownShown = false;
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Worn w = worn.get(event.getPlayer().getUniqueId());
        if (w != null) {
            w.ownShown = false;
        }
    }

    /**
     * Real passengers changed: the server's passengers packet dropped the backpack, mount again.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        remountLater(event.getMount());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        remountLater(event.getDismounted());
    }

    private void remountLater(Entity vehicle) {
        if (!(vehicle instanceof Player wearer)) {
            return;
        }
        var _ =
                rt.tasks()
                        .later(
                                1,
                                () -> {
                                    Worn w = worn.get(wearer.getUniqueId());
                                    RiderDisplay rider = w == null ? null : w.backpack;
                                    if (w == null || rider == null || !wearer.isOnline()) {
                                        return;
                                    }
                                    for (UUID uuid : w.backpackViewers) {
                                        Player viewer = Bukkit.getPlayer(uuid);
                                        if (viewer != null) {
                                            rider.remount(viewer, wearer);
                                        }
                                    }
                                    RiderDisplay own = w.backpackOwn;
                                    if (own != null && w.ownShown) {
                                        own.remount(wearer, wearer);
                                    }
                                });
    }

    /**
     * Where the backpack sits: hung from the neck and tilted with the body the way the player model
     * is drawn (upright, crouching forward, or lying while swimming and gliding).
     */
    private static Location backpackAt(
            Player player, Worn w, Pose pose, ShopSettings.Accessory cfg) {
        float yaw = w.body;
        Vector forward = forward(yaw);
        double neck = NECK_STANDING;
        double neckForward = 0;
        double tilt = 0;
        switch (pose) {
            case SNEAKING -> {
                neck = NECK_CROUCHING;
                tilt = CROUCH_TILT;
            }
            case SWIMMING, FALL_FLYING, SPIN_ATTACK -> {
                neck = NECK_LYING;
                neckForward = LYING_FORWARD;
                tilt = 90;
            }
            default -> {}
        }
        double below = NECK_STANDING - cfg.backpackHeight();
        double behind = cfg.backpackBack();
        double t = Math.toRadians(tilt);
        double alongForward = neckForward - below * Math.sin(t) - behind * Math.cos(t);
        double up = neck - below * Math.cos(t) + behind * Math.sin(t);
        Location at = where(player).add(forward.multiply(alongForward)).add(0, up, 0);
        at.setYaw(yaw + cfg.backpackYaw());
        at.setPitch((float) tilt);
        return at;
    }

    // ------------------------------------------------------------------ balloon

    private void updateBalloon(
            Player player, Worn w, @Nullable CosmeticDef def, ShopSettings.Accessory cfg) {
        HarborId id = def == null ? null : def.id();
        ItemDisplay display = w.balloon;
        boolean moved =
                display != null
                        && (!display.isValid()
                                || !display.getWorld().equals(player.getWorld())
                                || display.getLocation().distanceSquared(where(player)) > 256);
        if (!Objects.equals(id, w.balloonId) || moved) {
            remove(display);
            remove(w.string);
            w.balloon = null;
            w.string = null;
            w.balloonPos = null;
            w.balloonId = id;
            display = null;
        }
        if (def == null) {
            return;
        }
        float yaw = w.body;
        Vector forward = forward(yaw);
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Vector feet = where(player).toVector();
        Vector target =
                feet.clone()
                        .add(right.clone().multiply(cfg.balloonSide()))
                        .add(forward.clone().multiply(-0.3))
                        .add(new Vector(0, cfg.balloonHeight(), 0));
        Vector before = w.balloonPos;
        Vector pos =
                before == null
                        ? target
                        : before.clone()
                                .add(target.clone().subtract(before).multiply(cfg.balloonFollow()));
        Vector drift = before == null ? new Vector() : pos.clone().subtract(before);
        w.balloonPos = pos;
        Vector shown = pos.clone().add(new Vector(0, 0.08 * Math.sin(tick / 10.0), 0));
        // Entity rotation stays 0 so the transformation works in world axes: face the body yaw,
        // and lean the top back against the way it drifts, like a balloon dragged on a string
        Location at = shown.toLocation(player.getWorld(), 0, 0);
        Transformation pose = balloonPose(yaw, drift);
        if (display == null) {
            ItemDisplay spawned = spawnItem(at, def, cfg.followTicks());
            spawned.setInterpolationDuration(cfg.followTicks());
            spawned.setTransformation(pose);
            w.balloon = spawned;
        } else {
            display.teleport(at);
            display.setInterpolationDelay(0);
            display.setTransformation(pose);
        }
        // String: from the right hand to the knot under the balloon
        Vector hand =
                feet.clone()
                        .add(right.clone().multiply(0.35))
                        .add(new Vector(0, player.isSneaking() ? 0.6 : 0.85, 0));
        Vector knot = shown.clone().add(new Vector(0, -0.3, 0));
        Vector dir = knot.clone().subtract(hand);
        float length = (float) dir.length();
        Quaternionf turn =
                new Quaternionf()
                        .rotationTo(
                                new Vector3f(0, 1, 0),
                                new Vector3f(
                                                (float) dir.getX(),
                                                (float) dir.getY(),
                                                (float) dir.getZ())
                                        .normalize());
        Transformation shape =
                new Transformation(
                        new Vector3f(),
                        turn,
                        new Vector3f((float) STRING_WIDTH, length, (float) STRING_WIDTH),
                        new Quaternionf());
        Location from = hand.toLocation(player.getWorld());
        BlockDisplay string = w.string;
        if (string == null || !string.isValid()) {
            w.string =
                    player.getWorld()
                            .spawn(
                                    from,
                                    BlockDisplay.class,
                                    d -> {
                                        d.setPersistent(false);
                                        d.setBlock(Material.WHITE_WOOL.createBlockData());
                                        d.setTeleportDuration(1);
                                        d.setInterpolationDuration(1);
                                        d.setTransformation(shape);
                                    });
        } else {
            string.teleport(from);
            string.setInterpolationDelay(0);
            string.setTransformation(shape);
        }
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Body yaw the way the client computes it for a player it draws (LivingEntity body turn):
     * walking turns the body toward the walking direction (backwards walking keeps it facing
     * forward), and otherwise the body only follows the head once the head is turned more than 50
     * degrees away from it. The server's own body yaw follows the head almost directly, so a
     * backpack using it would swing with every head movement.
     */
    private static void trackBody(Player player, Worn w) {
        Location loc = where(player);
        float head = loc.getYaw();
        if (!w.tracked) {
            w.body = head;
            w.lastX = loc.getX();
            w.lastZ = loc.getZ();
            w.tracked = true;
            return;
        }
        double dx = loc.getX() - w.lastX;
        double dz = loc.getZ() - w.lastZ;
        w.lastX = loc.getX();
        w.lastZ = loc.getZ();
        float target = w.body;
        if (dx * dx + dz * dz > 0.0025) {
            float walk = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
            float off = Math.abs(wrap(head - walk));
            target = off > 95f && off < 265f ? walk - 180f : walk;
        }
        if (dx * dx + dz * dz > 64) {
            w.body = head; // teleported: start over
            return;
        }
        w.body += wrap(target - w.body) * 0.3f;
        float turn = wrap(head - w.body);
        if (Math.abs(turn) > MAX_HEAD_TURN) {
            w.body += turn - Math.signum(turn) * MAX_HEAD_TURN;
        }
        w.body = wrap(w.body);
    }

    /** Balloon rotation: facing the body yaw, leaning back against its drift (world axes). */
    private static Transformation balloonPose(float yaw, Vector drift) {
        Quaternionf lean = new Quaternionf();
        double speed = Math.hypot(drift.getX(), drift.getZ());
        if (speed > 1.0e-4) {
            float angle = (float) -Math.min(MAX_BALLOON_LEAN, speed * BALLOON_LEAN_PER_BLOCK);
            Vector3f axis =
                    new Vector3f((float) drift.getZ(), 0, (float) -drift.getX()).normalize();
            lean.rotateAxis(angle, axis);
        }
        Quaternionf face = new Quaternionf().rotateY((float) Math.toRadians(-yaw));
        return new Transformation(new Vector3f(), lean, new Vector3f(1, 1, 1), face);
    }

    /** Degrees wrapped to [-180, 180). */
    private static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) {
            d -= 360f;
        }
        if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    /** Horizontal facing of a yaw (Minecraft: yaw 0 faces +Z). */
    private static Vector forward(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vector(-Math.sin(rad), 0, Math.cos(rad));
    }

    static ItemDisplay spawnItem(Location at, CosmeticDef def, int smooth) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemModels.apply(stack, def.model());
        return at.getWorld()
                .spawn(
                        at,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setItemStack(stack);
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setTeleportDuration(smooth);
                        });
    }

    private static void remove(@Nullable Entity entity) {
        if (entity != null && entity.isValid()) {
            entity.remove();
        }
    }

    private static void clear(Worn w) {
        dropBackpack(w);
        remove(w.balloon);
        remove(w.string);
    }

    /** The player's location (never null for an online player). */
    private static Location where(Player player) {
        return java.util.Objects.requireNonNull(player.getLocation());
    }
}
