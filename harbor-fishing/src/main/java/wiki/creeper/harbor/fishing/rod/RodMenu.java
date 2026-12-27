package wiki.creeper.harbor.fishing.rod;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.core.api.EquipmentPayments;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;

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
        if (ItemProtection.locked(rod)) {
            msg.send(player, "equipment.locked");
            return;
        }
        if (rod.getAmount() != 1
                || !api.service(EquipmentPayments.class).orElseThrow().available(player)) {
            msg.send(player, "equipment.busy");
            return;
        }
        if (busy.test(player)) {
            msg.send(player, "fishing.rod.busy");
            return;
        }
        int heldSlot = inv.getHeldItemSlot();
        ItemStack snapshot = rod.clone();
        Map<ItemDef.Type, ItemDef> attached = rods.parts(rod);
        var content = api.content().snapshot();
        var session = api.players().get(player);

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
                    click -> {
                        if (click.getClick() == ClickType.LEFT)
                            menu.afterClick(
                                    player,
                                    () ->
                                            act(
                                                    player, heldSlot, snapshot, content, session,
                                                    slot, null));
                    });
        }
        int shown = 0;
        for (Source source : carried(inv).values()) {
            ItemDef def = source.def();
            ItemDef current = attached.get(def.type());
            if ((current != null && current.id().equals(def.id())) || shown >= CARRIED) {
                continue;
            }
            menu.button(
                    carriedSlot(shown++),
                    withLore(
                            source.stack().asQuantity(1),
                            msg.get(
                                    "fishing.rod.menu.attach",
                                    Placeholder.component("slot", rods.slotName(def.type())),
                                    Placeholder.component("name", rods.itemName(def))),
                            msg.get("fishing.rod.menu.click_attach")),
                    click -> {
                        if (click.getClick() == ClickType.LEFT)
                            menu.afterClick(
                                    player,
                                    () ->
                                            act(
                                                    player,
                                                    heldSlot,
                                                    snapshot,
                                                    content,
                                                    session,
                                                    def.type(),
                                                    source));
                    });
        }
        if (shown == 0) {
            menu.button(
                    31,
                    MenuIcons.of(Material.BARRIER, msg.get("fishing.rod.menu.empty"), List.of()),
                    null);
        }
        menu.open(player);
    }

    private void act(
            Player player,
            int heldSlot,
            ItemStack snapshot,
            wiki.creeper.harbor.common.content.ContentSnapshot content,
            wiki.creeper.harbor.core.api.HarborPlayer session,
            ItemDef.Type slot,
            @Nullable Source source) {
        PlayerInventory inv = player.getInventory();
        if (!player.isOnline()
                || !session.equals(api.players().get(player.getUniqueId()).orElse(null))) return;
        String blocked = null;
        if (inv.getHeldItemSlot() != heldSlot
                || !snapshot.equals(inv.getItemInMainHand())
                || !content.equals(api.content().snapshot())) blocked = "fishing.rod.changed";
        else if (busy.test(player)) blocked = "fishing.rod.busy";
        else if (!api.service(EquipmentPayments.class).orElseThrow().available(player))
            blocked = "equipment.busy";
        if (blocked != null) {
            api.messages().send(player, blocked);
            player.closeInventory();
            return;
        }
        if (exchange(player, snapshot, slot, source)) open(player);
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

    private record Source(int index, ItemStack stack, ItemDef def) {}

    private Map<ItemId, Source> carried(PlayerInventory inv) {
        Map<ItemId, Source> result = new LinkedHashMap<>();
        var storage = inv.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            var stack = storage[i];
            if (stack == null || stack.isEmpty() || ItemProtection.locked(stack)) continue;
            var def =
                    rods.rodDef(stack).filter(d -> RodParts.SLOTS.contains(d.type())).orElse(null);
            if (def == null) continue;
            var old = result.get(def.id());
            // Prefer a singleton so that a full bag still has room for the outgoing part.
            if (old == null || (old.stack().getAmount() > 1 && stack.getAmount() == 1))
                result.put(def.id(), new Source(i, stack.clone(), def));
        }
        return result;
    }

    /** Plan the swap using detached stacks. No slot changes until both halves are validated. */
    private boolean exchange(
            Player player, ItemStack held, ItemDef.Type slot, @Nullable Source source) {
        var inv = player.getInventory();
        var before = inv.getStorageContents();
        var after = before.clone();
        var old = rods.parts(held).get(slot);
        ItemStack returned = old == null ? null : rods.original(held, old);
        if (rods.occupied(held, slot) && (returned == null || ItemProtection.locked(returned))) {
            api.messages().send(player, "fishing.rod.invalid_part");
            return false;
        }
        var rod = held.clone();
        if (source != null) {
            var original = source.stack();
            if (source.index() == inv.getHeldItemSlot()
                    || !original.equals(before[source.index()])
                    || ItemProtection.locked(original)
                    || source.def().type() != slot
                    || source.def().equals(old)) {
                api.messages().send(player, "fishing.rod.no_part");
                return false;
            }
            var part = original.asQuantity(1);
            byte[] extra =
                    part.equals(api.items().create(source.def(), 1))
                            ? null
                            : part.serializeAsBytes();
            rods.setPart(rod, slot, source.def().id(), extra);
            after[source.index()] =
                    original.getAmount() == 1
                            ? null
                            : original.asQuantity(original.getAmount() - 1);
        } else {
            if (old == null) return false;
            rods.setPart(rod, slot, null);
        }
        after[inv.getHeldItemSlot()] = rod;
        boolean overflow = returned != null && !place(after, returned);
        try {
            inv.setStorageContents(after);
            if (overflow && returned != null)
                DockBag.defer(player.getPersistentDataContainer(), List.of(returned));
        } catch (RuntimeException failure) {
            inv.setStorageContents(before);
            throw failure;
        }
        var id = player.getUniqueId();
        var work = api.players().saveNow(id);
        api.players().holdSession(id, work);
        var _ =
                work.exceptionally(
                        error -> {
                            org.slf4j.LoggerFactory.getLogger(RodMenu.class)
                                    .error("낚싯대 부품 저장 지연 {}", id, error);
                            api.players().saveSoon(id);
                            return null;
                        });
        if (returned != null) {
            ItemReceipt.show(
                    api.messages(),
                    player,
                    overflow ? "fishing.rod.return_pending" : "receipt.inventory",
                    returned.effectiveName(),
                    1);
        }
        if (source != null) {
            if (!api.flags().hasPlayer(id, "journey/fitting")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        id,
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/fitting");
            }
            api.messages()
                    .send(
                            player,
                            "fishing.rod.attached",
                            Placeholder.component("name", rods.itemName(source.def())),
                            Placeholder.component("slot", rods.slotName(slot)));
        } else if (old != null)
            api.messages()
                    .send(
                            player,
                            "fishing.rod.detached",
                            Placeholder.component("name", rods.itemName(old)));
        return true;
    }

    private static boolean place(ItemStack[] slots, ItemStack part) {
        int empty = -1;
        for (int i = 0; i < slots.length; i++) {
            ItemStack stack = slots[i];
            if (stack == null || stack.isEmpty()) {
                if (empty < 0) empty = i;
            } else if (stack.getAmount() < stack.getMaxStackSize() && stack.isSimilar(part)) {
                slots[i] = stack.asQuantity(stack.getAmount() + 1);
                return true;
            }
        }
        if (empty < 0) return false;
        slots[empty] = part;
        return true;
    }
}
