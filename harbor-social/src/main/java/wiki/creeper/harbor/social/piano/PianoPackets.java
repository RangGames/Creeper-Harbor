package wiki.creeper.harbor.social.piano;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.Collections;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * Keeps the player's items off the client while a piano is open: the keys are drawn over the
 * inventory slots too. Every item packet on its way out is blanked (the real inventory is never
 * touched); the real contents are sent again on close.
 */
final class PianoPackets {

    private static final String HANDLER = "harbor_piano";

    private PianoPackets() {}

    /** Starts blanking. Queued on the network thread before anything sent after it. */
    static void hide(Player player) {
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null
                                    || channel.pipeline().get("packet_handler") == null) {
                                return;
                            }
                            channel.pipeline().addBefore("packet_handler", HANDLER, new Blank());
                        });
    }

    /** Stops blanking and sends the real inventory again. */
    static void show(Player player) {
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null) {
                                channel.pipeline().remove(HANDLER);
                            }
                        });
        player.updateInventory();
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    private static final class Blank extends ChannelDuplexHandler {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, blank(msg), promise);
        }

        private static Object blank(Object msg) {
            return switch (msg) {
                case ClientboundContainerSetContentPacket p ->
                        new ClientboundContainerSetContentPacket(
                                p.containerId(),
                                p.stateId(),
                                Collections.nCopies(p.items().size(), ItemStack.EMPTY),
                                ItemStack.EMPTY);
                case ClientboundContainerSetSlotPacket p ->
                        new ClientboundContainerSetSlotPacket(
                                p.getContainerId(), p.getStateId(), p.getSlot(), ItemStack.EMPTY);
                case ClientboundSetPlayerInventoryPacket p ->
                        new ClientboundSetPlayerInventoryPacket(p.slot(), ItemStack.EMPTY);
                case ClientboundSetCursorItemPacket _ ->
                        new ClientboundSetCursorItemPacket(ItemStack.EMPTY);
                default -> msg;
            };
        }
    }
}
