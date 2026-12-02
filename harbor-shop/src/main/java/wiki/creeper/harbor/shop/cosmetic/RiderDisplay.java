package wiki.creeper.harbor.shop.cosmetic;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.jspecify.annotations.Nullable;

/**
 * An item display that exists only on clients and rides a player there (proposed; the way
 * HMCCosmetics mounts backpacks). The server never spawns it: it is built with {@code createEntity}
 * (not added to the world) only to produce its spawn and data packets, and the mount is a
 * passengers packet sent to viewers. Clients then draw it glued to the player with no position lag,
 * and the server's own teleport rules (no cross-world teleport with passengers) never see a
 * passenger. Rotation is the display's transformation, interpolated on clients.
 *
 * <p>Several riders can sit on one player (backpack, name tag): every passengers packet lists all
 * client-only riders a viewer has for that wearer, so mounting one never drops another. When a
 * viewer stops tracking the wearer its riders are removed from that client (they would stay behind
 * as loose entities), and owners send them again when tracking starts. Main thread only.
 */
final class RiderDisplay {

    /** Client-only riders sent, per wearer and viewer (entity IDs). */
    private static final Map<UUID, Map<UUID, Set<Integer>>> MOUNTED = new HashMap<>();

    private final Display display;
    private final net.minecraft.world.entity.Entity handle;
    private @Nullable UUID wearer;

    private RiderDisplay(Display display, int smoothTicks) {
        this.display = display;
        display.setInterpolationDuration(smoothTicks);
        display.setInterpolationDelay(0);
        this.handle = ((CraftEntity) display).getHandle();
    }

    /** An item display rider (backpack). */
    static RiderDisplay item(Location at, ItemStack stack, int smoothTicks) {
        ItemDisplay display = at.getWorld().createEntity(at, ItemDisplay.class);
        display.setItemStack(stack);
        display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        return new RiderDisplay(display, smoothTicks);
    }

    /** A text display rider facing the camera (name tag). */
    static RiderDisplay text(Location at, Component text) {
        TextDisplay display = at.getWorld().createEntity(at, TextDisplay.class);
        display.text(text);
        display.setBillboard(Display.Billboard.CENTER);
        display.setDefaultBackground(true);
        display.setShadowed(false);
        return new RiderDisplay(display, 1);
    }

    /** The display whose data is sent; change it, then {@link #flush}. */
    Display display() {
        return display;
    }

    int id() {
        return handle.getId();
    }

    /** Spawns it for one viewer and mounts it on the wearer (with the wearer's real passengers). */
    void show(Player viewer, Player wearer) {
        this.wearer = wearer.getUniqueId();
        MOUNTED.computeIfAbsent(wearer.getUniqueId(), k -> new HashMap<>())
                .computeIfAbsent(viewer.getUniqueId(), k -> new LinkedHashSet<>())
                .add(handle.getId());
        Location at = java.util.Objects.requireNonNull(wearer.getLocation());
        List<Packet<? super ClientGamePacketListener>> bundle = new ArrayList<>(3);
        bundle.add(
                new ClientboundAddEntityPacket(
                        handle.getId(),
                        handle.getUUID(),
                        at.getX(),
                        at.getY() + wearer.getHeight(),
                        at.getZ(),
                        0f,
                        0f,
                        handle.getType(),
                        0,
                        Vec3.ZERO,
                        0d));
        List<SynchedEntityData.DataValue<?>> data = handle.getEntityData().getNonDefaultValues();
        if (data != null) {
            bundle.add(new ClientboundSetEntityDataPacket(handle.getId(), data));
        }
        bundle.add(mountPacket(viewer, wearer));
        send(viewer, new ClientboundBundlePacket(bundle));
    }

    /** Re-sends the mount (after the server changed the wearer's real passengers). */
    void remount(Player viewer, Player wearer) {
        send(viewer, mountPacket(viewer, wearer));
    }

    void hide(Player viewer) {
        UUID w = wearer;
        Map<UUID, Set<Integer>> byViewer = w == null ? null : MOUNTED.get(w);
        if (byViewer != null) {
            Set<Integer> ids = byViewer.get(viewer.getUniqueId());
            if (ids != null) {
                ids.remove(handle.getId());
            }
        }
        send(viewer, new ClientboundRemoveEntitiesPacket(handle.getId()));
    }

    /**
     * Sets the transformation (from the top of the wearer, world axes); {@link #flush} sends it.
     */
    void transform(Transformation shape) {
        if (!shape.equals(display.getTransformation())) {
            display.setInterpolationDelay(0);
            display.setTransformation(shape);
        }
    }

    /** Sends changed data (transformation) to the viewers. */
    void flush(Iterable<Player> viewers) {
        List<SynchedEntityData.DataValue<?>> dirty = handle.getEntityData().packDirty();
        if (dirty == null || dirty.isEmpty()) {
            return;
        }
        ClientboundSetEntityDataPacket packet =
                new ClientboundSetEntityDataPacket(handle.getId(), dirty);
        for (Player viewer : viewers) {
            send(viewer, packet);
        }
    }

    /** The wearer's real passengers plus every client-only rider this viewer has for them. */
    private static ClientboundSetPassengersPacket mountPacket(Player viewer, Player wearer) {
        List<Entity> real = wearer.getPassengers();
        Set<Integer> riders = riders(wearer.getUniqueId(), viewer.getUniqueId());
        int[] ids = new int[real.size() + riders.size()];
        int n = 0;
        for (Entity e : real) {
            ids[n++] = e.getEntityId();
        }
        for (int id : riders) {
            ids[n++] = id;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(wearer.getEntityId());
            buf.writeVarIntArray(ids);
            return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    private static Set<Integer> riders(UUID wearer, UUID viewer) {
        Map<UUID, Set<Integer>> byViewer = MOUNTED.get(wearer);
        Set<Integer> ids = byViewer == null ? null : byViewer.get(viewer);
        return ids == null ? Set.of() : ids;
    }

    /** Mounts all client-only riders again (the server's passengers packet dropped them). */
    static void remountAll(Player wearer) {
        Map<UUID, Set<Integer>> byViewer = MOUNTED.get(wearer.getUniqueId());
        if (byViewer == null) {
            return;
        }
        for (Map.Entry<UUID, Set<Integer>> e : List.copyOf(byViewer.entrySet())) {
            Player viewer = Bukkit.getPlayer(e.getKey());
            if (viewer != null && !e.getValue().isEmpty()) {
                send(viewer, mountPacket(viewer, wearer));
            }
        }
    }

    /**
     * The viewer no longer tracks the wearer (out of range, world change, quit): their client
     * dropped the wearer, so remove the riders too and forget them.
     */
    static void untracked(Player viewer, UUID wearer) {
        Map<UUID, Set<Integer>> byViewer = MOUNTED.get(wearer);
        Set<Integer> ids = byViewer == null ? null : byViewer.remove(viewer.getUniqueId());
        if (ids != null && !ids.isEmpty()) {
            send(
                    viewer,
                    new ClientboundRemoveEntitiesPacket(ids.stream().mapToInt(i -> i).toArray()));
        }
    }

    /** A player left: drop them as wearer and as viewer. */
    static void forget(UUID player) {
        MOUNTED.remove(player);
        MOUNTED.values().forEach(byViewer -> byViewer.remove(player));
    }

    private static void send(Player viewer, Packet<?> packet) {
        var connection = ((CraftPlayer) viewer).getHandle().connection;
        if (connection != null) {
            connection.send(packet);
        }
    }
}
