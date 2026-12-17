package wiki.creeper.harbor.social.piano;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import net.kyori.adventure.key.Key;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;

/**
 * Keeps the player's items off the client while a piano is open: the keys are drawn over the
 * inventory slots too. Only temporary key lights are shown (the real inventory is never touched);
 * the real contents are sent again on close.
 */
final class PianoPackets {

    private static final String HANDLER = "harbor_piano";

    private PianoPackets() {}

    /** Starts blanking. Queued on the network thread before anything sent after it. */
    static void hide(Player player, PianoScreen screen) {
        var lamp = org.bukkit.inventory.ItemStack.of(Material.PAPER);
        lamp.setData(DataComponentTypes.ITEM_MODEL, Key.key(PianoScreen.LIGHT));
        lamp.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        var blank = new Blank(screen, CraftItemStack.asNMSCopy(lamp));
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null
                                    || channel.pipeline().get("packet_handler") == null) {
                                return;
                            }
                            channel.pipeline().addBefore("packet_handler", HANDLER, blank);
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

    /** Refresh only the client overlay, never a real inventory slot. */
    static void refresh(Player player, int slot) {
        var handle = ((CraftPlayer) player).getHandle();
        var menu = handle.containerMenu;
        handle.connection.send(
                new ClientboundContainerSetSlotPacket(
                        menu.containerId, menu.getStateId(), slot, ItemStack.EMPTY));
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    private static final class Blank extends ChannelDuplexHandler {
        private final PianoScreen screen;
        private final ItemStack lamp;
        private int id = -1;

        Blank(PianoScreen screen, ItemStack lamp) {
            this.screen = screen;
            this.lamp = lamp;
        }

        private ItemStack tile(int container, int slot) {
            return id == container && screen.lit(slot) ? lamp.copy() : ItemStack.EMPTY;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, blank(msg), promise);
        }

        private Object blank(Object msg) {
            return switch (msg) {
                case ClientboundOpenScreenPacket p -> {
                    id = p.getContainerId();
                    yield msg;
                }
                case ClientboundContainerSetContentPacket p -> {
                    var view = new ArrayList<ItemStack>(p.items().size());
                    for (int i = 0; i < p.items().size(); i++) view.add(tile(p.containerId(), i));
                    yield new ClientboundContainerSetContentPacket(
                            p.containerId(), p.stateId(), view, ItemStack.EMPTY);
                }
                case ClientboundContainerSetSlotPacket p ->
                        new ClientboundContainerSetSlotPacket(
                                p.getContainerId(),
                                p.getStateId(),
                                p.getSlot(),
                                tile(p.getContainerId(), p.getSlot()));
                case ClientboundSetPlayerInventoryPacket p ->
                        new ClientboundSetPlayerInventoryPacket(p.slot(), ItemStack.EMPTY);
                case ClientboundSetCursorItemPacket _ ->
                        new ClientboundSetCursorItemPacket(ItemStack.EMPTY);
                default -> msg;
            };
        }
    }
}
