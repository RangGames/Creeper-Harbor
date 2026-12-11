package wiki.creeper.harbor.shop.cosmetic;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;

/**
 * What the client sees in the emote wheel's slots. The wheel is a six row chest screen whose lower
 * cells lie over the player's own inventory rows, so every item packet on its way to the client is
 * rewritten while the screen is open: each slot shows the wheel's picture item (an invisible model
 * carrying the emote's name) and the player's own items stay off the screen. The real inventory is
 * never touched; the handler goes before the real contents are sent back on close.
 */
final class EmoteWheelPackets {

    private static final String HANDLER = "harbor_emote_wheel";

    private EmoteWheelPackets() {}

    /**
     * Starts rewriting for this player. {@code view} holds the 90 slots of the screen (54 chest
     * slots, then the 27 + 9 of the player); called before the screen opens, so the filter is in
     * place for the open packets and takes the container id from them.
     */
    static void listen(Player player, List<org.bukkit.inventory.ItemStack> view) {
        List<ItemStack> items = new ArrayList<>(view.size());
        for (org.bukkit.inventory.ItemStack stack : view) {
            items.add(CraftItemStack.asNMSCopy(stack));
        }
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get("packet_handler") == null) {
                                return;
                            }
                            if (channel.pipeline().get(HANDLER) != null) {
                                channel.pipeline().remove(HANDLER);
                            }
                            channel.pipeline()
                                    .addBefore("packet_handler", HANDLER, new Filter(items));
                        });
    }

    /** Stops it. Queued on the network thread before anything the caller sends after it. */
    static void unlisten(Player player) {
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null) {
                                channel.pipeline().remove(HANDLER);
                            }
                        });
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    private static final class Filter extends ChannelDuplexHandler {
        private final List<ItemStack> view;
        private int containerId = -1;

        Filter(List<ItemStack> view) {
            this.view = view;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, rewrite(msg), promise);
        }

        private ItemStack at(int slot) {
            return slot >= 0 && slot < view.size() ? view.get(slot).copy() : ItemStack.EMPTY;
        }

        private Object rewrite(Object msg) {
            return switch (msg) {
                case ClientboundOpenScreenPacket p -> {
                    containerId = p.getContainerId();
                    yield msg;
                }
                case ClientboundContainerSetContentPacket p -> {
                    List<ItemStack> items = new ArrayList<>(p.items().size());
                    for (int i = 0; i < p.items().size(); i++) {
                        items.add(p.containerId() == containerId ? at(i) : ItemStack.EMPTY);
                    }
                    yield new ClientboundContainerSetContentPacket(
                            p.containerId(), p.stateId(), items, ItemStack.EMPTY);
                }
                case ClientboundContainerSetSlotPacket p ->
                        new ClientboundContainerSetSlotPacket(
                                p.getContainerId(),
                                p.getStateId(),
                                p.getSlot(),
                                p.getContainerId() == containerId
                                        ? at(p.getSlot())
                                        : ItemStack.EMPTY);
                case ClientboundSetPlayerInventoryPacket p ->
                        new ClientboundSetPlayerInventoryPacket(p.slot(), ItemStack.EMPTY);
                case ClientboundSetCursorItemPacket _ ->
                        new ClientboundSetCursorItemPacket(ItemStack.EMPTY);
                default -> msg;
            };
        }
    }
}
