package wiki.creeper.harbor.mahjong;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;

/**
 * A vanilla client opens its own inventory without a packet, except while riding a mount with
 * server-controlled inventory. The unsaddled mount exists only for this viewer. The server has no
 * vehicle to open, and movement input still arrives independently of vehicle movement.
 */
final class RhythmSeat {
    private int id = -1;

    void attach(Player p, Location camera) {
        detach(p);
        var connection = ((CraftPlayer) p).getHandle().connection;
        if (connection == null) return;
        var at = camera.clone().subtract(0, 3, 0);
        var horse = at.getWorld().createEntity(at, Horse.class);
        horse.setInvisible(true);
        horse.setSilent(true);
        horse.setGravity(false);
        horse.setAI(false);
        var entity = ((CraftEntity) horse).getHandle();
        var data = entity.getEntityData().getNonDefaultValues();
        if (data == null) return;
        id = entity.getId();
        connection.send(
                new ClientboundBundlePacket(
                        List.of(
                                new ClientboundAddEntityPacket(
                                        id,
                                        entity.getUUID(),
                                        at.getX(),
                                        at.getY(),
                                        at.getZ(),
                                        0f,
                                        0f,
                                        entity.getType(),
                                        0,
                                        Vec3.ZERO,
                                        0d),
                                new ClientboundSetEntityDataPacket(id, data),
                                passengers(id, p.getEntityId()),
                                new ClientboundSetActionBarTextPacket(Component.empty()))));
    }

    void detach(Player p) {
        if (id == -1) return;
        int previous = id;
        id = -1;
        var connection = ((CraftPlayer) p).getHandle().connection;
        if (connection != null) connection.send(new ClientboundRemoveEntitiesPacket(previous));
    }

    static ClientboundSetPassengersPacket passengers(int seat, int viewer) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(seat);
            buf.writeVarIntArray(new int[] {viewer});
            return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }
}
