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
 * player's right shoulder and bobs, tied to the player's hand by a vanilla leash. Displays are not
 * passengers (passengers would block teleports) and not persistent. Hidden while the pet hide
 * conditions hold, in spectator mode or while invisible. Main thread only.
 */
public final class AccessoryManager implements Listener {

    private static final class Worn {
        @Nullable HarborId backpackId;
        @Nullable Color backpackDye;

        /** Client-only backpack riding the wearer, and who has been sent it. */
        @Nullable RiderDisplay backpack;

        final Set<UUID> backpackViewers = new HashSet<>();

        /** The wearer's own copy (sent only to the wearer). */
        @Nullable RiderDisplay backpackOwn;

        boolean ownShown;
        boolean ownUnderwater;
        long restoreAt;
        @Nullable UUID wearer;

        @Nullable HarborId balloonId;
        @Nullable Color balloonDye;
        @Nullable ItemDisplay balloon;
        @Nullable BalloonLead lead;
        @Nullable Vector balloonPos;

        /** Body yaw as a client draws it for this player (see {@link #trackBody}). */
        float body;

        double lastX;
        double lastZ;

        boolean tracked;

        boolean balloonHidden;
    }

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
            Worn w = worn.get(wearer.getUniqueId());
            if (w != null && w.lead != null) w.lead.hide(event.getPlayer());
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
            boolean hidden =
                    player.getGameMode() == GameMode.SPECTATOR
                            || player.isDead()
                            || cosmetics.suppressed(player);
            // A posed emote's body (EmoteBody) wears the backpack while the player is invisible;
            // the balloon stays
            boolean posing = NapBody.posing(player);
            boolean invisible = player.isInvisible() && !posing;
            updateBackpack(
                    player,
                    w,
                    hidden || player.isInvisible()
                            ? null
                            : equipped(player, CosmeticDef.Category.BACKPACK),
                    cfg);
            updateBalloon(
                    player,
                    w,
                    hidden || invisible ? null : equipped(player, CosmeticDef.Category.BALLOON),
                    cfg);
        }
    }

    private @Nullable CosmeticDef equipped(Player player, CosmeticDef.Category slot) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).filter(d -> d.model() != null).orElse(null);
    }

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
     * The wearer's own copy. It stays visible while they turn (hiding it on fast turns made it
     * blink out on every change of direction).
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
            w.ownUnderwater = false;
            w.restoreAt = 0;
            w.backpackOwn = own;
            w.ownShown = false;
        }
        // Keep the wet model briefly while bobbing at the surface (proposed: six ticks).
        if (player.isUnderWater()) {
            w.restoreAt = tick + 6;
        }
        boolean underwater = tick < w.restoreAt;
        if (underwater != w.ownUnderwater) {
            ItemStack stack = look(def, dye);
            if (underwater && def.model() != null) {
                // A pack without a dive variant retains the original dyed model.
                ItemModels.apply(stack, def.model() + "_underwater");
            }
            ((ItemDisplay) own.display()).setItemStack(stack);
            w.ownUnderwater = underwater;
        }
        if (!w.ownShown) {
            own.show(player, player);
            w.ownShown = true;
        }
        own.transform(shape);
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
            if (w.lead != null) w.lead.clear();
            w.balloon = null;
            w.lead = null;
            w.balloonHidden = false;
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
            display = spawned;
            w.lead = new BalloonLead(display, def);
        } else {
            display.teleport(at);
            display.setInterpolationDelay(0);
            display.setTransformation(pose);
        }
        boolean hide = cosmetics.hiddenFromSelf(player.getUniqueId());
        if (hide != w.balloonHidden) {
            if (hide) player.hideEntity(plugin, display);
            else player.showEntity(plugin, display);
            w.balloonHidden = hide;
        }
        if (w.lead != null) w.lead.update(player, display, at, pose);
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
        if (w.lead != null) w.lead.clear();
    }
}
