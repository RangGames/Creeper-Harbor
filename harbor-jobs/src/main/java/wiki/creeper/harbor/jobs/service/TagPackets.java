package wiki.creeper.harbor.jobs.service;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import wiki.creeper.harbor.core.item.UsageTags;

/** Add usage badges to outgoing inventory copies only. */
public final class TagPackets implements Listener {
    private static final String KEY = "harbor_ingredient_hints";

    @EventHandler
    public void join(PlayerJoinEvent e) {
        install(e.getPlayer(), true);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        install(e.getPlayer(), false);
    }

    public static void stop() {
        Bukkit.getOnlinePlayers().forEach(p -> install(p, false));
    }

    private static void install(Player p, boolean attach) {
        var channel = ((CraftPlayer) p).getHandle().connection.connection.channel;
        channel.eventLoop()
                .execute(
                        () -> {
                            var pipe = channel.pipeline();
                            if (pipe.get(KEY) != null) pipe.remove(KEY);
                            if (attach && pipe.get("packet_handler") != null)
                                pipe.addBefore("packet_handler", KEY, new Filter());
                        });
    }

    private static final class Filter extends ChannelDuplexHandler {
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            Object view =
                    switch (msg) {
                        case ClientboundContainerSetContentPacket p ->
                                new ClientboundContainerSetContentPacket(
                                        p.containerId(),
                                        p.stateId(),
                                        p.items().stream().map(Filter::tag).toList(),
                                        tag(p.carriedItem()));
                        case ClientboundContainerSetSlotPacket p ->
                                new ClientboundContainerSetSlotPacket(
                                        p.getContainerId(),
                                        p.getStateId(),
                                        p.getSlot(),
                                        tag(p.getItem()));
                        case ClientboundSetPlayerInventoryPacket p ->
                                new ClientboundSetPlayerInventoryPacket(
                                        p.slot(), tag(p.contents()));
                        case ClientboundSetCursorItemPacket p ->
                                new ClientboundSetCursorItemPacket(tag(p.contents()));
                        default -> msg;
                    };
            super.write(ctx, view, promise);
        }

        private static ItemStack tag(ItemStack stack) {
            if (stack.isEmpty()) return stack;
            var model = stack.get(DataComponents.ITEM_MODEL);
            var label =
                    UsageTags.label(
                            model == null
                                    ? net.minecraft.core.registries.BuiltInRegistries.ITEM
                                            .getKey(stack.getItem())
                                            .toString()
                                    : model.toString());
            if (label == null) return stack;
            var old = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
            var lines = new java.util.ArrayList<>(old.lines());
            if (lines.stream().anyMatch(l -> UsageTags.currentBadge(l.getString()))) return stack;
            lines.removeIf(l -> UsageTags.managedText(l.getString()));
            if (lines.size() >= 256) return stack;
            lines.add(io.papermc.paper.adventure.PaperAdventure.asVanilla(label));
            var copy = stack.copy();
            copy.set(DataComponents.LORE, new ItemLore(lines));
            return copy;
        }
    }
}
