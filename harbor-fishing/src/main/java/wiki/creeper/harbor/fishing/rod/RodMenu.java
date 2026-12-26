package wiki.creeper.harbor.fishing.rod;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.Locs;

/**
 * /낚싯대: attach and detach the line, float and reel of the rod in the main hand (proposed UI for "8.
 * System design" 2 rod attachments). A five-row chest menu, main thread only:
 *
 * <ul>
 *   <li>top row (information only): the rod with its enchantments
 *   <li>row 1: the three part slots, centred (click an attached part to detach it, the item comes
 *       back)
 *   <li>rows 3-4, 7 columns with a margin on both sides: the part types carried in the inventory
 *       (click one to attach it; the part already in that slot comes back)
 * </ul>
 */
public final class RodMenu {

    private static final int ROWS = 5;

    /** Line, float and reel, in {@link RodParts#SLOTS} order. */
    private static final int[] PART_SLOTS = {11, 13, 15};

    private static final int COLUMNS = 7;

    /** Carried part types shown: rows 3-4. */
    private static final int CARRIED = 2 * COLUMNS;

    /** Slot of the i-th carried part type: rows 3-4, columns 1-7. */
    private static int carriedSlot(int index) {
        return 9 * (3 + index / COLUMNS) + 1 + index % COLUMNS;
    }

    private final HarborApi api;
    private final RodParts rods;
    private final Predicate<Player> busy;

    /**
     * @param busy whether the player is fishing (parts cannot change mid-cast or mid-fight)
     */
    public RodMenu(HarborApi api, RodParts rods, Predicate<Player> busy) {
        this.api = api;
        this.rods = rods;
        this.busy = busy;
    }

    public void open(Player player) {
        MessageService msg = api.messages();
        PlayerInventory inv = player.getInventory();
        ItemStack rod = inv.getItemInMainHand();
        if (!RodParts.isRod(rod)) {
            msg.send(player, "fishing.rod.not_holding");
            return;
        }
        if (busy.test(player)) {
            msg.send(player, "fishing.rod.busy");
            return;
        }
        int heldSlot = inv.getHeldItemSlot();
        ItemStack snapshot = rod.clone();
        Map<ItemDef.Type, ItemDef> attached = rods.parts(rod);

        // Chest menu (proposed, was a Dialog): the rod at the top, its three part slots (click to
        // detach), and the parts in the bag below (click to attach; the old part comes back)
        Menu menu = new Menu(msg.get("fishing.rod.menu.title"), ROWS);
        menu.band(0);
        List<Component> rodLore = new ArrayList<>();
        rods.enchants(rod)
                .forEach(
                        (e, level) ->
                                rodLore.add(
                                        msg.get(
                                                "fishing.rod.lore.enchant",
                                                Placeholder.component("name", rods.enchantName(e)),
                                                Placeholder.component(
                                                        "level", rods.levelName(level)))));
        if (!rodLore.isEmpty()) {
            rodLore.add(Component.empty());
        }
        rodLore.add(msg.get("fishing.rod.menu.body"));
        menu.button(
                4,
                MenuIcons.of(
                        rod,
                        msg.get(
                                "fishing.rod.menu.rod",
                                Placeholder.component("name", rod.effectiveName())),
                        rodLore),
                null);
        for (int i = 0; i < RodParts.SLOTS.size() && i < PART_SLOTS.length; i++) {
            ItemDef.Type slot = RodParts.SLOTS.get(i);
            ItemDef part = attached.get(slot);
            if (part == null) {
                menu.button(
                        PART_SLOTS[i],
                        MenuIcons.of(
                                Material.LIGHT_GRAY_STAINED_GLASS_PANE,
                                msg.get(
                                        "fishing.rod.menu.slot_empty",
                                        Placeholder.component("slot", rods.slotName(slot))),
                                List.of(msg.get("fishing.rod.menu.slot_hint"))),
                        null);
                continue;
            }
            menu.button(
                    PART_SLOTS[i],
                    withLore(
                            api.items().create(part, 1),
                            msg.get(
                                    "fishing.rod.menu.detach",
                                    Placeholder.component("slot", rods.slotName(slot)),
                                    Placeholder.component("name", rods.itemName(part))),
                            msg.get("fishing.rod.menu.click_detach")),
                    e ->
                            act(
                                    player,
                                    heldSlot,
                                    snapshot,
                                    () -> detach(player, inv.getItemInMainHand(), slot)));
        }
        int shown = 0;
        for (Map.Entry<ItemId, ItemDef> e : carried(inv).entrySet()) {
            ItemDef def = e.getValue();
            ItemDef current = attached.get(def.type());
            if ((current != null && current.id().equals(def.id())) || shown >= CARRIED) {
                continue;
            }
            menu.button(
                    carriedSlot(shown++),
                    withLore(
                            api.items().create(def, 1),
                            msg.get(
                                    "fishing.rod.menu.attach",
                                    Placeholder.component("slot", rods.slotName(def.type())),
                                    Placeholder.component("name", rods.itemName(def))),
                            msg.get("fishing.rod.menu.click_attach")),
                    click ->
                            act(
                                    player,
                                    heldSlot,
                                    snapshot,
                                    () -> attach(player, inv.getItemInMainHand(), def)));
        }
        if (shown == 0) {
            menu.button(
                    31,
                    MenuIcons.of(Material.BARRIER, msg.get("fishing.rod.menu.empty"), List.of()),
                    null);
        }
        menu.open(player);
    }

    /** Re-checks the rod in hand and the fishing state, runs the change, then redraws. */
    private void act(Player player, int heldSlot, ItemStack snapshot, BooleanSupplier change) {
        PlayerInventory inv = player.getInventory();
        if (!player.isOnline()) {
            return;
        }
        ItemStack now = inv.getItemInMainHand();
        if (inv.getHeldItemSlot() != heldSlot || !now.isSimilar(snapshot)) {
            api.messages().send(player, "fishing.rod.changed");
            player.closeInventory();
            return;
        }
        if (busy.test(player)) {
            api.messages().send(player, "fishing.rod.busy");
            player.closeInventory();
            return;
        }
        if (change.getAsBoolean()) {
            open(player);
        }
    }

    /** The item itself as the icon, with its own lore and one click hint. */
    private static ItemStack withLore(ItemStack item, Component name, Component hint) {
        List<Component> lore = new ArrayList<>();
        ItemLore own = item.getData(DataComponentTypes.LORE);
        if (own != null) {
            lore.addAll(own.lines());
        }
        lore.add(Component.empty());
        lore.add(hint);
        return MenuIcons.of(item, name, lore);
    }

    /** Takes one part of the definition from the inventory and attaches it (swapping). */
    boolean attach(Player player, ItemStack rod, ItemDef def) {
        PlayerInventory inv = player.getInventory();
        ItemStack[] storage = inv.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            ItemStack stack = storage[i];
            if (stack == null || i == inv.getHeldItemSlot() || !isPart(stack, def.id())) {
                continue;
            }
            stack.setAmount(stack.getAmount() - 1);
            inv.setItem(i, stack.getAmount() <= 0 ? null : stack);
            Optional<ItemId> previous = rods.partId(rod, def.type());
            rods.setPart(rod, def.type(), def.id());
            inv.setItemInMainHand(rod);
            if (!api.flags().hasPlayer(player.getUniqueId(), "journey/fitting")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        player.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/fitting");
            }
            previous.ifPresent(id -> giveBack(player, id));
            api.messages()
                    .send(
                            player,
                            "fishing.rod.attached",
                            Placeholder.component("name", rods.itemName(def)),
                            Placeholder.component("slot", rods.slotName(def.type())));
            return true;
        }
        api.messages().send(player, "fishing.rod.no_part");
        return false;
    }

    /** Detaches a slot and returns the part. */
    boolean detach(Player player, ItemStack rod, ItemDef.Type slot) {
        Optional<ItemId> part = rods.partId(rod, slot);
        if (part.isEmpty()) {
            return false;
        }
        rods.setPart(rod, slot, null);
        player.getInventory().setItemInMainHand(rod);
        giveBack(player, part.get());
        api.content()
                .snapshot()
                .get(ItemDef.TYPE, part.get().id())
                .ifPresent(
                        def ->
                                api.messages()
                                        .send(
                                                player,
                                                "fishing.rod.detached",
                                                Placeholder.component("name", rods.itemName(def))));
        return true;
    }

    // ------------------------------------------------------------------ Internal

    private Map<ItemId, ItemDef> carried(PlayerInventory inv) {
        Map<ItemId, ItemDef> result = new LinkedHashMap<>();
        for (ItemStack stack : inv.getStorageContents()) {
            partDef(stack).ifPresent(d -> result.putIfAbsent(d.id(), d));
        }
        return result;
    }

    private Optional<ItemDef> partDef(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        return api.items()
                .read(stack)
                .filter(i -> i instanceof HarborItem.Plain)
                .map(i -> (HarborItem.Plain) i)
                .flatMap(p -> api.content().snapshot().get(ItemDef.TYPE, p.id().id()))
                .filter(d -> RodParts.SLOTS.contains(d.type()));
    }

    private boolean isPart(ItemStack stack, ItemId id) {
        return partDef(stack).map(d -> d.id().equals(id)).orElse(false);
    }

    /** Returns a detached part (dropped at the feet for the owner when the inventory is full). */
    private void giveBack(Player player, ItemId id) {
        api.content()
                .snapshot()
                .get(ItemDef.TYPE, id.id())
                .ifPresent(
                        def -> {
                            ItemStack stack = api.items().create(def, 1);
                            for (ItemStack left :
                                    ItemReceipt.withDrop(api.messages(), player, stack).values()) {
                                Item dropped = player.getWorld().dropItem(Locs.of(player), left);
                                dropped.setOwner(player.getUniqueId());
                            }
                        });
    }
}
