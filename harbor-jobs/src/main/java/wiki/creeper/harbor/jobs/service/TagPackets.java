package wiki.creeper.harbor.jobs.service;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.core.item.UsageTags;

/** Filter individual sound packets and add usage badges to outgoing inventory copies only. */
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
        UUID id = p.getUniqueId();
        var channel = ((CraftPlayer) p).getHandle().connection.connection.channel;
        channel.eventLoop()
                .execute(
                        () -> {
                            var pipe = channel.pipeline();
                            if (pipe.get(KEY) != null) pipe.remove(KEY);
                            if (attach && pipe.get("packet_handler") != null)
                                pipe.addBefore("packet_handler", KEY, new Filter(id));
                        });
    }

    private static final class Filter extends ChannelDuplexHandler {
        private final UUID id;

        Filter(UUID id) {
            this.id = id;
        }

        // Click predictions describe the stack the client saw. Compare them against the same
        // badge projection used on output, otherwise vanilla replays an old pickup over a newer
        // placement. The actual items and the server's click logic stay untouched.
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof ServerboundContainerClickPacket click) {
                var changed = new Int2ObjectOpenHashMap<HashedStack>(click.changedSlots().size());
                for (var entry : click.changedSlots().int2ObjectEntrySet()) {
                    changed.put(entry.getIntKey(), prediction(entry.getValue()));
                }
                msg =
                        new ServerboundContainerClickPacket(
                                click.containerId(),
                                click.stateId(),
                                click.slotNum(),
                                click.buttonNum(),
                                click.containerInput(),
                                changed,
                                prediction(click.carriedItem()));
            }
            super.channelRead(ctx, msg);
        }

        private static HashedStack prediction(HashedStack seen) {
            return seen.equals(HashedStack.EMPTY)
                    ? seen
                    : (actual, hasher) -> seen.matches(tag(actual), hasher);
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            if (msg instanceof ClientboundSoundPacket
                    || msg instanceof ClientboundSoundEntityPacket) {
                if (muted(msg, SoundPreferences.current(id))) {
                    promise.trySuccess();
                    return;
                }
            } else if (msg instanceof ClientboundBundlePacket bundle) {
                var prefs = SoundPreferences.current(id);
                if (prefs.muted() != 0) {
                    var kept =
                            new java.util.ArrayList<
                                    net.minecraft.network.protocol.Packet<
                                            ? super ClientGamePacketListener>>();
                    boolean changed = false;
                    for (var child : bundle.subPackets()) {
                        if (muted(child, prefs)) changed = true;
                        else kept.add(child);
                    }
                    if (changed) {
                        if (kept.isEmpty()) promise.trySuccess();
                        else super.write(ctx, new ClientboundBundlePacket(kept), promise);
                        return;
                    }
                }
            }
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

        private static boolean muted(Object msg, SoundPreferences prefs) {
            if (prefs.muted() == 0) return false;
            return switch (msg) {
                case ClientboundSoundPacket p ->
                        !prefs.accepts(p.getSound().value().location().toString());
                case ClientboundSoundEntityPacket p ->
                        !prefs.accepts(p.getSound().value().location().toString());
                default -> false;
            };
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
            // Menu buttons can share a model with a recipe ingredient (e.g. the Q&A star).
            if (stack.hasNonDefault(DataComponents.ITEM_NAME)
                    || stack.has(DataComponents.CUSTOM_NAME)) {
                var data = stack.get(DataComponents.CUSTOM_DATA);
                if (data == null
                        || !data.copyTag()
                                .getCompoundOrEmpty(CraftItemStack.PDC_CUSTOM_DATA_KEY)
                                .contains("harbor:id")) return stack;
            }
            lines.removeIf(l -> UsageTags.managedText(l.getString()));
            if (lines.size() >= 256) return stack;
            lines.add(io.papermc.paper.adventure.PaperAdventure.asVanilla(label));
            var copy = stack.copy();
            copy.set(DataComponents.LORE, new ItemLore(lines));
            return copy;
        }
    }
}
