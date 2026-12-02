package wiki.creeper.harbor.shop.cosmetic;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * Client-only lying pose for the nap emote. The vanilla client recomputes every player's pose each
 * tick and only keeps SLEEPING while the player has a sleeping position, so a server-side pose
 * flips straight back to standing. This sends viewers a sleeping position (and the SLEEPING pose)
 * for the napper without changing anything on the server; the client moves a sleeper onto the spot
 * only when a real bed is there, so the player stays where they lie.
 */
final class NapPose {

    private static final EntityDataAccessor<Pose> POSE = accessor(Entity.class, "DATA_POSE");
    private static final EntityDataAccessor<Optional<BlockPos>> SLEEPING_POS =
            accessor(LivingEntity.class, "SLEEPING_POS_ID");

    private NapPose() {}

    /** Shows the player lying down to everyone tracking them (call again for new viewers). */
    static void show(Player sleeper) {
        var handle = ((CraftPlayer) sleeper).getHandle();
        send(
                sleeper,
                new ClientboundSetEntityDataPacket(
                        handle.getId(),
                        List.of(
                                SynchedEntityData.DataValue.create(POSE, Pose.SLEEPING),
                                SynchedEntityData.DataValue.create(
                                        SLEEPING_POS, Optional.of(handle.blockPosition())))));
    }

    /** Back to the server's real pose. */
    static void clear(Player sleeper) {
        var handle = ((CraftPlayer) sleeper).getHandle();
        send(
                sleeper,
                new ClientboundSetEntityDataPacket(
                        handle.getId(),
                        List.of(
                                SynchedEntityData.DataValue.create(
                                        SLEEPING_POS, handle.getSleepingPos()),
                                SynchedEntityData.DataValue.create(POSE, handle.getPose()))));
    }

    private static void send(Player sleeper, ClientboundSetEntityDataPacket packet) {
        for (Player viewer : sleeper.getTrackedBy()) {
            var connection = ((CraftPlayer) viewer).getHandle().connection;
            if (connection != null) {
                connection.send(packet);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> EntityDataAccessor<T> accessor(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return (EntityDataAccessor<T>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("entity data field missing: " + name, e);
        }
    }
}
