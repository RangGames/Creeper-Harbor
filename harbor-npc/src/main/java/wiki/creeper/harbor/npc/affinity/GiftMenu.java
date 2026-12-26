package wiki.creeper.harbor.npc.affinity;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.content.NpcDef;

/** Favourites are promoted only after the player discovered that specific gift. */
final class GiftMenu {

    private static final int ROWS = 5;

    /** Inventory items shown: rows 1-4. */
    private static final int LIST_SLOTS = 36;

    /** Favourites first. */
    private static final List<GiftReaction> ORDER =
            List.of(
                    GiftReaction.LOVE,
                    GiftReaction.LIKE,
                    GiftReaction.NORMAL,
                    GiftReaction.DISLIKE);

    private final HarborApi api;
    private final AffinityManager affinity;
    private final GiftDelivery delivery;

    GiftMenu(HarborApi api, AffinityManager affinity, GiftDelivery delivery) {
        this.delivery = delivery;
        this.api = api;
        this.affinity = affinity;
    }

    private record Entry(
            int slot, ItemStack stack, HarborItem item, Optional<GiftReaction> reaction) {}

    static int sortTier(Optional<GiftReaction> reaction) {
        return ORDER.indexOf(reaction.orElse(GiftReaction.NORMAL));
    }

    void open(Player player, NpcDef def) {
        var msg = api.messages();
        boolean preview =
                api.content()
                        .snapshot()
                        .single(wiki.creeper.harbor.common.content.type.Balance.TYPE)
                        .bool("npc.affinity.gift_preview", true);
        List<Entry> entries = new ArrayList<>();
        var reserved = delivery.reserved(player);
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) {
                continue;
            }
            Optional<HarborItem> item = affinity.giftItem(def, stack);
            int required = reserved.getOrDefault(slot, 0);
            if (item.isEmpty() || !GiftPolicy.spare(stack.getAmount(), required)) continue;
            entries.add(
                    new Entry(
                            slot,
                            stack.asQuantity(stack.getAmount() - required),
                            item.get(),
                            affinity.knownReaction(player, def, item.get())));
        }
        if (preview) {
            entries.sort(java.util.Comparator.comparingInt(e -> sortTier(e.reaction())));
        }
        Menu menu =
                new Menu(
                        msg.get(
                                "npc.gift.menu.title",
                                Placeholder.component(
                                        "npc", affinity.displayName(player, def.id()))),
                        ROWS);
        menu.detached();
        menu.band(0);
        String level = affinity.levelInfo(player.getUniqueId(), def.id()).name();
        int points = affinity.points(player.getUniqueId(), def.id());
        LocalDate today = api.time().gameDay();
        menu.button(
                4,
                icon(
                        Material.POPPY,
                        msg.get(
                                "npc.gift.menu.info",
                                Placeholder.component(
                                        "npc", affinity.displayName(player, def.id()))),
                        List.of(
                                msg.get(
                                        "resident.gift.level",
                                        Placeholder.unparsed("level", level),
                                        Placeholder.unparsed("points", String.valueOf(points))),
                                msg.get(
                                        "npc.gift.menu.left",
                                        Placeholder.unparsed(
                                                "left",
                                                String.valueOf(
                                                        affinity.giftsLeft(player, def, today)))),
                                Component.empty(),
                                msg.get("resident.gift.hint"))),
                click -> menu.afterClick(player, () -> affinity.book().profile(player, def.id())));
        for (int i = 0; i < entries.size() && i < LIST_SLOTS; i++) {
            Entry e = entries.get(i);
            ItemStack shown = e.stack().clone();
            shown.setAmount(Math.min(e.stack().getAmount(), shown.getMaxStackSize()));
            List<Component> lore = new ArrayList<>();
            ItemLore old = shown.getData(DataComponentTypes.LORE);
            if (old != null) {
                lore.addAll(old.lines());
            }
            lore.add(Component.empty());
            if (preview) {
                lore.add(
                        plain(
                                msg.get(
                                        e.reaction()
                                                .map(r -> "resident.taste." + r.key())
                                                .orElse("resident.gift.unknown"))));
                lore.add(Component.empty());
            }
            lore.add(plain(msg.get("resident.gift.click")));
            shown.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
            int slot = e.slot();
            menu.button(
                    9 + i,
                    shown,
                    click -> {
                        if (click.getClick() != org.bukkit.event.inventory.ClickType.LEFT) return;
                        menu.afterClick(
                                player,
                                () -> delivery.confirm(player, def, slot, e.stack(), e.item()));
                    });
        }
        if (entries.isEmpty()) {
            menu.button(
                    22, icon(Material.BARRIER, msg.get("npc.gift.menu.empty"), List.of()), null);
        }
        menu.open(player);
    }

    private static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static ItemStack icon(Material m, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(m);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        List<Component> lines = new ArrayList<>();
        lore.forEach(c -> lines.add(plain(c)));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return stack;
    }
}
