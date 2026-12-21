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

/**
 * Gift chest (proposed, replaces "hold the item in your hand"). Main thread only.
 *
 * <ul>
 *   <li>top row (information only): affinity level and gifts left today
 *   <li>rows 1-4: the player's inventory items (all nine columns, so the 36 inventory slots fit
 *       without paging), each with how the NPC is likely to react (balance.yml
 *       npc.affinity.gift_preview), sorted favourites first. A click gifts one of that item
 * </ul>
 */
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

    GiftMenu(HarborApi api, AffinityManager affinity) {
        this.api = api;
        this.affinity = affinity;
    }

    private record Entry(int slot, ItemStack stack, HarborItem item, GiftReaction reaction) {}

    void open(Player player, NpcDef def) {
        var msg = api.messages();
        boolean preview =
                api.content()
                        .snapshot()
                        .single(wiki.creeper.harbor.common.content.type.Balance.TYPE)
                        .bool("npc.affinity.gift_preview", true);
        List<Entry> entries = new ArrayList<>();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) {
                continue;
            }
            Optional<HarborItem> item = affinity.giftItem(def, stack);
            if (item.isEmpty()) continue;
            entries.add(
                    new Entry(
                            slot,
                            stack,
                            item.get(),
                            affinity.reactionFor(affinity.baseFor(def, item.get()))));
        }
        if (preview) {
            entries.sort(java.util.Comparator.comparingInt(e -> ORDER.indexOf(e.reaction())));
        }
        Menu menu =
                new Menu(
                        msg.get(
                                "npc.gift.menu.title",
                                Placeholder.component(
                                        "npc", affinity.displayName(player, def.id()))),
                        ROWS);
        menu.band(0);
        int level = affinity.level(player.getUniqueId(), def.id());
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
                                        "npc.gift.menu.level",
                                        Placeholder.unparsed("level", String.valueOf(level)),
                                        Placeholder.unparsed("points", String.valueOf(points))),
                                msg.get(
                                        "npc.gift.menu.left",
                                        Placeholder.unparsed(
                                                "left",
                                                String.valueOf(
                                                        affinity.giftsLeft(player, def, today)))),
                                Component.empty(),
                                msg.get("npc.gift.menu.hint"))),
                null);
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
                lore.add(plain(msg.get("npc.gift.menu.reaction." + e.reaction().key())));
                lore.add(Component.empty());
            }
            lore.add(plain(msg.get("npc.gift.menu.click")));
            shown.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
            int slot = e.slot();
            menu.button(9 + i, shown, click -> affinity.giftFromSlot(player, def, slot, e.item()));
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
