package wiki.creeper.harbor.shop.cosmetic;

import static wiki.creeper.harbor.shop.cosmetic.AccessoryGeometry.backpackShape;
import static wiki.creeper.harbor.shop.cosmetic.AccessoryGeometry.balloonPose;
import static wiki.creeper.harbor.shop.cosmetic.AccessoryGeometry.forward;
import static wiki.creeper.harbor.shop.cosmetic.AccessoryGeometry.where;
import static wiki.creeper.harbor.shop.cosmetic.AccessoryGeometry.wrap;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import io.papermc.paper.event.player.PlayerUntrackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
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
        @Nullable Color backpackDye;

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
        @Nullable Color balloonDye;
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

    /**
     * Head turn speed (degrees per tick) above which the wearer's own backpack hides for a moment.
     */
    private static final float SPIN_DEGREES_PER_TICK = 25f;

    private static final long SPIN_HIDE_TICKS = 4;

    /** How far the head may turn away from the body before the body follows (vanilla). */
    private static final float MAX_HEAD_TURN = 50f;

    private final Plugin plugin;
    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final DyeManager dyes;
    private final Map<UUID, Worn> worn = new HashMap<>();
    private long tick;

    public AccessoryManager(
            Plugin plugin, ShopRuntime rt, CosmeticManager cosmetics, DyeManager dyes) {
        this.plugin = plugin;
        this.rt = rt;
        this.cosmetics = cosmetics;
        this.dyes = dyes;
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
        RiderDisplay.forget(event.getPlayer().getUniqueId());
    }

    /** A viewer's client dropped the wearer: drop its client-only riders (backpack, name tag). */
    @EventHandler
    public void onUntrack(PlayerUntrackEntityEvent event) {
        if (event.getEntity() instanceof Player wearer) {
            RiderDisplay.untracked(event.getPlayer(), wearer.getUniqueId());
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
        Color dye = def == null ? null : dyes.color(player.getUniqueId(), def);
        if (!Objects.equals(id, w.backpackId) || !Objects.equals(dye, w.backpackDye)) {
            dropBackpack(w);
            w.backpackId = id;
            w.backpackDye = dye;
        }
        if (def == null) {
            return;
        }
        RiderDisplay rider = w.backpack;
        if (rider == null) {
            rider = RiderDisplay.item(where(player), look(def, dye), cfg.followTicks());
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
        Transformation shape = backpackShape(player, w.body, pose, cfg);
        rider.transform(shape);
        rider.flush(viewers);
        updateOwnBackpack(player, w, def, dye, shape, cfg);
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
            @Nullable Color dye,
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
            own = RiderDisplay.item(where(player), look(def, dye), 1);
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
     * Real passengers changed: the server's passengers packet dropped the client-only riders
     * (backpack, name tag), mount them again.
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
                                    if (wearer.isOnline()) {
                                        RiderDisplay.remountAll(wearer);
                                    }
                                });
    }

    // ------------------------------------------------------------------ balloon

    private void updateBalloon(
            Player player, Worn w, @Nullable CosmeticDef def, ShopSettings.Accessory cfg) {
        HarborId id = def == null ? null : def.id();
        Color dye = def == null ? null : dyes.color(player.getUniqueId(), def);
        ItemDisplay display = w.balloon;
        boolean moved =
                display != null
                        && (!display.isValid()
                                || !display.getWorld().equals(player.getWorld())
                                || display.getLocation().distanceSquared(where(player)) > 256);
        if (!Objects.equals(id, w.balloonId) || !Objects.equals(dye, w.balloonDye) || moved) {
            remove(display);
            remove(w.string);
            w.balloon = null;
            w.string = null;
            w.balloonPos = null;
            w.balloonId = id;
            w.balloonDye = dye;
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
            ItemDisplay spawned = spawnItem(at, def, dye, cfg.followTicks());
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

    /** The item a backpack or balloon display shows (its model, with the dye color if any). */
    static ItemStack look(CosmeticDef def, @Nullable Color dye) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemModels.apply(stack, def.model());
        DyeManager.tint(stack, dye);
        return stack;
    }

    static ItemDisplay spawnItem(Location at, CosmeticDef def, @Nullable Color dye, int smooth) {
        ItemStack stack = look(def, dye);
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
}
