package wiki.creeper.harbor.fishing.session;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;
import wiki.creeper.harbor.core.gui.MenuIcons;

/**
 * /미끼: choose which bait type in the inventory casts use, without holding it in the off hand
 * (proposed). Off-hand bait still comes first ({@link BaitStacks}). The chest menu:
 *
 * <ul>
 *   <li>top row (information only): the bait in use and how bait is spent
 *   <li>middle rows (as many as needed, 7 columns with a margin on both sides): the bait types the
 *       player carries with their counts and effects (the item lore), the chosen one glinting
 *   <li>bottom row (controls): clear the choice, only when a bait is chosen
 * </ul>
 */
final class BaitMenu {

    private record Entry(ItemDef def, ItemStack sample, int count) {}

    private static final int COLUMNS = 7;

    private static final int MAX_LIST_ROWS = 4;

    private final HarborApi api;
    private final BaitStacks baits;

    private final FishingManager fishing;

    BaitMenu(HarborApi api, BaitStacks baits, FishingManager fishing) {
        this.fishing = fishing;
        this.api = api;
        this.baits = baits;
    }

    void open(Player player) {
        if (fishing.busy(player)) {
            player.sendMessage("찌를 회수한 뒤 미끼를 바꿔 주세요. 지금 낚시는 계속됩니다.");
            return;
        }
        MessageService msg = api.messages();
        UUID uuid = player.getUniqueId();
        Map<ItemId, Entry> carried = new LinkedHashMap<>();
        for (ItemStack item : player.getInventory().getStorageContents()) {
            collect(carried, item);
        }
        collect(carried, player.getInventory().getItemInOffHand());
        Optional<ItemId> chosen = baits.chosen(uuid);
        if (carried.isEmpty() && chosen.isEmpty()) {
            msg.send(player, "fishing.bait.menu.empty");
            return;
        }

        Optional<ItemDef> chosenDef =
                chosen.flatMap(id -> api.content().snapshot().get(ItemDef.TYPE, id.id()));
        List<Component> info = new ArrayList<>();
        baits.bait(player.getInventory().getItemInOffHand())
                .ifPresent(
                        d ->
                                info.add(
                                        msg.get(
                                                "fishing.bait.menu.offhand",
                                                Placeholder.component("name", name(d)))));
        if (!info.isEmpty()) {
            info.add(Component.empty());
        }
        info.add(msg.get("fishing.bait.menu.body"));

        // Chest menu (proposed, was a Dialog): one icon per bait type, the chosen one glowing
        List<Entry> entries = List.copyOf(carried.values());
        int listRows = Math.clamp((entries.size() + COLUMNS - 1) / COLUMNS, 1, MAX_LIST_ROWS);
        int lastRow = listRows + 1;
        Menu menu = new Menu(msg.get("fishing.bait.menu.title"), lastRow + 1);
        menu.band(0).band(lastRow);
        menu.button(
                4,
                MenuIcons.of(
                        chosenDef.isPresent() ? Material.FISHING_ROD : Material.STRING,
                        chosenDef.isPresent()
                                ? msg.get(
                                        "fishing.bait.menu.current",
                                        Placeholder.component("name", name(chosenDef.get())))
                                : msg.get("fishing.bait.menu.current_none"),
                        info),
                null);
        for (int i = 0; i < entries.size() && i < listRows * COLUMNS; i++) {
            Entry e = entries.get(i);
            boolean selected = chosen.map(e.def().id()::equals).orElse(false);
            List<Component> lore = new ArrayList<>();
            ItemLore own = e.sample().getData(DataComponentTypes.LORE);
            if (own != null) {
                lore.addAll(own.lines());
            }
            lore.add(Component.empty());
            lore.add(
                    msg.get(
                            selected
                                    ? "fishing.bait.menu.click_selected"
                                    : "fishing.bait.menu.click"));
            ItemStack icon =
                    MenuIcons.of(
                            e.sample(),
                            msg.get(
                                    selected
                                            ? "fishing.bait.menu.entry_selected"
                                            : "fishing.bait.menu.entry",
                                    Placeholder.component("name", name(e.def())),
                                    Placeholder.unparsed("count", String.valueOf(e.count()))),
                            lore);
            icon.resetData(DataComponentTypes.MAX_STACK_SIZE);
            icon.setAmount(Math.max(1, Math.min(64, e.count())));
            if (selected) {
                icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            ItemDef def = e.def();
            int position = MenuGrid.slot(i, entries.size(), 1, listRows, COLUMNS);
            menu.selected(position, selected);
            menu.button(
                    position,
                    icon,
                    click -> {
                        player.closeInventory();
                        save(player, def.id(), "fishing.bait.chosen", name(def));
                    });
        }
        if (chosen.isPresent()) {
            menu.button(
                    9 * lastRow + 4,
                    MenuIcons.of(
                            Material.BARRIER,
                            msg.get("fishing.bait.menu.clear"),
                            List.of(msg.get("fishing.bait.menu.clear_tip"))),
                    click -> {
                        player.closeInventory();
                        save(player, null, "fishing.bait.cleared", Component.empty());
                    });
        }
        menu.open(player);
    }

    private void save(Player player, @Nullable ItemId bait, String key, Component name) {
        if (fishing.busy(player)) return;
        var _ =
                baits.choose(player.getUniqueId(), bait)
                        .handle(
                                (ok, error) -> {
                                    api.messages()
                                            .send(
                                                    player,
                                                    error == null
                                                            ? key
                                                            : "fishing.bait.save_failed",
                                                    Placeholder.component("name", name));
                                    return null;
                                });
    }

    private void collect(Map<ItemId, Entry> carried, ItemStack item) {
        baits.bait(item)
                .ifPresent(
                        def ->
                                carried.merge(
                                        def.id(),
                                        new Entry(def, item, item.getAmount()),
                                        (a, b) ->
                                                new Entry(
                                                        a.def(),
                                                        baits.prefer(
                                                                        b.sample(),
                                                                        a.sample(),
                                                                        a.def())
                                                                ? b.sample()
                                                                : a.sample(),
                                                        a.count() + b.count())));
    }

    private Component name(ItemDef def) {
        return api.messages()
                .get("item.name." + def.grade().key(), Placeholder.unparsed("name", def.name()));
    }
}
