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
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.Locs;

/**
 * /낚싯대: attach and detach the line, float and reel of the rod in the main hand (proposed UI for "8.
 * System design" 2 rod attachments). A chest menu shows the attached parts (click one to detach it,
 * the item comes back) and the parts carried in the inventory (click one to attach it; the part
 * already in that slot comes back). Main thread only.
 */
public final class RodMenu {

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
        Menu menu = new Menu(msg.get("fishing.rod.menu.title"), 6);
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
        int[] partSlots = {20, 22, 24};
        for (int i = 0; i < RodParts.SLOTS.size(); i++) {
            ItemDef.Type slot = RodParts.SLOTS.get(i);
            ItemDef part = attached.get(slot);
            if (part == null) {
                menu.button(
                        partSlots[i],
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
                    partSlots[i],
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
        int next = 36;
        for (Map.Entry<ItemId, ItemDef> e : carried(inv).entrySet()) {
            ItemDef def = e.getValue();
            ItemDef current = attached.get(def.type());
            if ((current != null && current.id().equals(def.id())) || next > 44) {
                continue;
            }
            menu.button(
                    next++,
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
        if (next == 36) {
            menu.button(
                    40,
                    MenuIcons.of(Material.BARRIER, msg.get("fishing.rod.menu.empty"), List.of()),
                    null);
        }
        ItemStack sep = MenuIcons.filler(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 27; i < 36; i++) {
            menu.button(i, sep, null);
        }
        menu.button(
                31, MenuIcons.of(Material.CHEST, msg.get("fishing.rod.menu.bag"), List.of()), null);
        menu.button(
                49,
                MenuIcons.of(Material.OAK_DOOR, msg.get("fishing.rod.menu.close"), List.of()),
                e -> player.closeInventory());
        MenuIcons.frame(menu, Material.LIGHT_BLUE_STAINED_GLASS_PANE);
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
                            for (ItemStack left : player.getInventory().addItem(stack).values()) {
                                Item dropped = player.getWorld().dropItem(Locs.of(player), left);
                                dropped.setOwner(player.getUniqueId());
                            }
                        });
    }
}
