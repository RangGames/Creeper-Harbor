package wiki.creeper.harbor.shop.cosmetic;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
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
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;

/**
 * An item display that exists only on clients and rides a player there (proposed; the way
 * HMCCosmetics mounts backpacks). The server never spawns it: it is built with {@code createEntity}
 * (not added to the world) only to produce its spawn and data packets, and the mount is a
 * passengers packet sent to viewers. Clients then draw it glued to the player with no position lag,
 * and the server's own teleport rules (no cross-world teleport with passengers) never see a
 * passenger. Rotation is the display's transformation, interpolated on clients. Main thread only.
 */
final class RiderDisplay {

    private final ItemDisplay display;
    private final net.minecraft.world.entity.Entity handle;

    RiderDisplay(Location at, ItemStack stack, int smoothTicks) {
        this.display = at.getWorld().createEntity(at, ItemDisplay.class);
        display.setItemStack(stack);
        display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        display.setInterpolationDuration(smoothTicks);
        display.setInterpolationDelay(0);
        this.handle = ((CraftEntity) display).getHandle();
    }

    int id() {
        return handle.getId();
    }

    /** Spawns it for one viewer and mounts it on the wearer (with the wearer's real passengers). */
    void show(Player viewer, Player wearer) {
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
        bundle.add(mountPacket(wearer));
        send(viewer, new ClientboundBundlePacket(bundle));
    }

    /** Re-sends the mount (after the server changed the wearer's real passengers). */
    void remount(Player viewer, Player wearer) {
        send(viewer, mountPacket(wearer));
    }

    void hide(Player viewer) {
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

    private ClientboundSetPassengersPacket mountPacket(Player wearer) {
        List<Entity> real = wearer.getPassengers();
        int[] ids = new int[real.size() + 1];
        for (int i = 0; i < real.size(); i++) {
            ids[i] = real.get(i).getEntityId();
        }
        ids[real.size()] = handle.getId();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(wearer.getEntityId());
            buf.writeVarIntArray(ids);
            return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    private static void send(Player viewer, Packet<?> packet) {
        var connection = ((CraftPlayer) viewer).getHandle().connection;
        if (connection != null) {
            connection.send(packet);
        }
    }
}
