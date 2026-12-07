package wiki.creeper.harbor.jobs.service;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.Collections;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * The job selection screen's packets: reads the player's container clicks off the wire (the server
 * drops a spectator's clicks before any event) and keeps their items off the client while the
 * screen is open.
 *
 * <p>The client is sent an empty container, but the server resends real slots after every click it
 * disagrees with, which made the inventory blink in. So every item packet on its way out is blanked
 * instead (the real inventory is never touched); the handler goes before the real contents are sent
 * back on close.
 */
final class JobScreenPackets {

    private static final String HANDLER = "harbor_job_select";

    private JobScreenPackets() {}

    /**
     * Starts reading clicks ({@code onClick} gets the raw slot on the network thread) and blanking
     * items for this player.
     */
    static void listen(Player player, IntConsumer onClick) {
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null
                                    || channel.pipeline().get("packet_handler") == null) {
                                return;
                            }
                            channel.pipeline()
                                    .addBefore("packet_handler", HANDLER, new Filter(onClick));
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

    /** Sends an empty container: the player's own items must not float on the screen. */
    static void hideItems(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        AbstractContainerMenu menu = handle.containerMenu;
        handle.connection.send(
                new ClientboundContainerSetContentPacket(
                        menu.containerId,
                        menu.incrementStateId(),
                        NonNullList.withSize(menu.slots.size(), ItemStack.EMPTY),
                        ItemStack.EMPTY));
    }

    /**
     * Sends the open six row screen again under another title, then the empty contents. Same
     * container id, so the client swaps the screen and the cursor stays where it is.
     */
    static void sendTitle(Player player, Component title) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        handle.connection.send(
                new ClientboundOpenScreenPacket(
                        handle.containerMenu.containerId,
                        MenuType.GENERIC_9x6,
                        PaperAdventure.asVanilla(title)));
        hideItems(player);
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    private static final class Filter extends ChannelDuplexHandler {
        private final IntConsumer onClick;

        Filter(IntConsumer onClick) {
            this.onClick = onClick;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof ServerboundContainerClickPacket click) {
                onClick.accept(click.slotNum());
            }
            super.channelRead(ctx, msg);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, blank(msg), promise);
        }

        /** The same packet with every item emptied. */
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
