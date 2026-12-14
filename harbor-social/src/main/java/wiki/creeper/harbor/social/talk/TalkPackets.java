package wiki.creeper.harbor.social.talk;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;

/**
 * Packets of the chat room screen.
 *
 * <ul>
 *   <li>The title is swapped by sending the same six row screen again under the same container id,
 *       so the client keeps the cursor where it is (the trick of the job selection screen).
 *   <li>While a room is open the client sees no items at all, as in the emote wheel: every item
 *       packet on its way out is rewritten so the screen's 90 slots show only the button bar (the
 *       player's hotbar row); the player's own items stay off the screen. The real inventory is
 *       never touched. Each screen puts its own filter in; a screen closing takes out only its own.
 * </ul>
 */
final class TalkPackets {

    private static final String HANDLER = "harbor_talk_screen";

    /** Slots of a six row chest screen: 54 of the chest, then 27 + 9 of the player. */
    static final int SLOTS = 90;

    private TalkPackets() {}

    static void retitle(Player player, Component title) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        handle.connection.send(
                new ClientboundOpenScreenPacket(
                        handle.containerMenu.containerId,
                        MenuType.GENERIC_9x6,
                        PaperAdventure.asVanilla(title)));
        player.updateInventory();
    }

    /**
     * Starts showing {@code view} (the 90 slots) for {@code owner}'s screen. Call before the screen
     * opens, so the filter is in place for the open packets and takes the container id from them.
     */
    static void listen(Player player, Object owner, List<org.bukkit.inventory.ItemStack> view) {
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
                                    .addBefore("packet_handler", HANDLER, new Filter(owner, items));
                        });
    }

    /**
     * Stops it if {@code owner}'s filter is still the one in place (a room opened over another
     * keeps its own). Queued on the network thread before anything the caller sends after it.
     */
    static void unlisten(Player player, Object owner) {
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) instanceof Filter f
                                    && f.owner.equals(owner)) {
                                channel.pipeline().remove(HANDLER);
                            }
                        });
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    private static final class Filter extends ChannelDuplexHandler {
        private final Object owner;
        private final List<ItemStack> view;
        private int containerId = -1;

        Filter(Object owner, List<ItemStack> view) {
            this.owner = owner;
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
