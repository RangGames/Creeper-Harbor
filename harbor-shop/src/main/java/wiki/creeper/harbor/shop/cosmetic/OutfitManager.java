package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;

/**
 * Outfits, hats and handheld cosmetics (cosmetic outfit / hat / handheld, proposed; one of each can
 * be worn together, like the armor and off-hand slots of HMCCosmetics). A handheld cosmetic is
 * shown only while the real off hand is empty. Nothing is shown while the wearer hides their own
 * cosmetics ({@link CosmeticManager#HIDDEN_FLAG}). The equipped outfit is only an appearance for
 * other players: each viewer tracking the wearer is sent a fake equipment item for the outfit's
 * slot (an item with the outfit's equipment asset and/or item model), while the wearer's real armor
 * and stats stay unchanged. The server re-sends real equipment when the wearer's equipment changes
 * or a viewer starts tracking them, so the fake item is sent again one tick later. The wearer also
 * sees their own looks (accessory.show_own_outfit; they show in their armor slots too, like
 * HMCCosmetics), sent again after inventory clicks and closes, which resync those slots, unless
 * they hide their cosmetics from themselves ({@link CosmeticManager#HIDDEN_SELF_FLAG}). In creative
 * mode the client sends its inventory back, so a look item coming back is swapped for the real item
 * of that slot (or dropped) and never becomes real. A dyeable look carries the wearer's dye color
 * ({@link DyeManager}). Main thread only.
 */
public final class OutfitManager implements Listener {

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final DyeManager dyes;

    /** Marks fake look items so a creative client sending them back is caught. */
    private static final NamespacedKey LOOK_KEY = new NamespacedKey("harbor", "shop_look");

    public OutfitManager(ShopRuntime rt, CosmeticManager cosmetics, DyeManager dyes) {
        this.rt = rt;
        this.cosmetics = cosmetics;
        this.dyes = dyes;
        dyes.onChange(this::refresh);
    }

    /** Categories drawn by this manager (a hat and an outfit can be worn together). */
    private static final List<CosmeticDef.Category> WORN =
            List.of(
                    CosmeticDef.Category.HAT,
                    CosmeticDef.Category.OUTFIT,
                    CosmeticDef.Category.HANDHELD);

    /** The wearer's equipped hat and outfit (those with a body slot). */
    private List<CosmeticDef> worn(Player wearer) {
        List<CosmeticDef> out = new ArrayList<>(3);
        if (cosmetics.hidden(wearer.getUniqueId())) {
            return out;
        }
        for (CosmeticDef.Category category : WORN) {
            HarborId id = rt.profile(wearer.getUniqueId()).equipped().get(category);
            if (id != null) {
                rt.cosmetic(id).filter(d -> d.wear() != null).ifPresent(out::add);
            }
        }
        return out;
    }

    static EquipmentSlot slot(CosmeticDef.Wear wear) {
        return switch (wear) {
            case HEAD -> EquipmentSlot.HEAD;
            case CHEST -> EquipmentSlot.CHEST;
            case LEGS -> EquipmentSlot.LEGS;
            case FEET -> EquipmentSlot.FEET;
            case OFF_HAND -> EquipmentSlot.OFF_HAND;
        };
    }

    /** The fake item showing a look (with a dye color for a dyeable one, null = its own color). */
    static ItemStack look(CosmeticDef def, CosmeticDef.Wear wear, @Nullable Color dye) {
        ItemStack stack =
                new ItemStack(
                        switch (wear) {
                            case HEAD, OFF_HAND -> Material.PAPER;
                            case CHEST -> Material.LEATHER_CHESTPLATE;
                            case LEGS -> Material.LEATHER_LEGGINGS;
                            case FEET -> Material.LEATHER_BOOTS;
                        });
        String equipment = def.equipment();
        if (equipment != null) {
            stack.setData(
                    DataComponentTypes.EQUIPPABLE,
                    Equippable.equippable(slot(wear)).assetId(Key.key(equipment)).build());
        }
        String model = def.model();
        if (model != null) {
            ItemModels.apply(stack, model);
        }
        DyeManager.tint(stack, dye);
        stack.editPersistentDataContainer(
                pdc -> pdc.set(LOOK_KEY, PersistentDataType.BYTE, (byte) 1));
        return stack;
    }

    /**
     * The look item sent to the wearer's own armor slots: named like the cosmetic (its shop name in
     * its grade colour, with its type below) instead of the base item's name (paper, leather
     * tunic).
     */
    private ItemStack ownLook(CosmeticDef def, CosmeticDef.Wear wear, @Nullable Color dye) {
        ItemStack stack = look(def, wear, dye);
        var msg = rt.api().messages();
        stack.setData(
                DataComponentTypes.ITEM_NAME,
                msg.get(
                        "item.name." + def.grade().key(),
                        Placeholder.unparsed("name", def.name())));
        Component type =
                msg.get("shop.category." + def.category().key())
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(type)));
        return stack;
    }

    /**
     * What others see on the wearer's armor slots: the outfit's look items, else the real item. For
     * a body standing in for the wearer (the nap emote's Mannequin).
     */
    public Map<EquipmentSlot, ItemStack> looks(Player wearer) {
        Map<EquipmentSlot, ItemStack> map = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot :
                List.of(
                        EquipmentSlot.HEAD,
                        EquipmentSlot.CHEST,
                        EquipmentSlot.LEGS,
                        EquipmentSlot.FEET)) {
            map.put(slot, wearer.getEquipment().getItem(slot).clone());
        }
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            if (wear != null && map.containsKey(slot(wear))) {
                map.put(slot(wear), look(def, wear, dyes.color(wearer.getUniqueId(), def)));
            }
        }
        return map;
    }

    /**
     * What a posed emote's body ({@link EmoteBody}) holds and wears for an invisible player: the
     * main hand, the off hand (or the handheld cosmetic while it is empty), the head item and the
     * backpack. Empty stacks where there is nothing to show.
     */
    record BodyItems(ItemStack main, ItemStack off, ItemStack head, ItemStack back) {}

    /**
     * The wearer's {@link BodyItems}. The head shows the hat look, else a real head item drawn as
     * an item (pumpkin, skull); armor drawn from an equipment asset (helmets, outfits) cannot be
     * drawn on the body's bones and is left out.
     */
    BodyItems bodyItems(Player wearer) {
        var inv = wearer.getInventory();
        ItemStack main = inv.getItemInMainHand().clone();
        ItemStack off = inv.getItemInOffHand().clone();
        ItemStack head = wearer.getEquipment().getItem(EquipmentSlot.HEAD).clone();
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            Color dye = dyes.color(wearer.getUniqueId(), def);
            if (wear == CosmeticDef.Wear.OFF_HAND && off.isEmpty()) {
                off = look(def, wear, dye);
            } else if (wear == CosmeticDef.Wear.HEAD) {
                head = look(def, wear, dye);
            }
        }
        Equippable equippable = head.getData(DataComponentTypes.EQUIPPABLE);
        if (equippable != null && equippable.assetId() != null) {
            head = ItemStack.empty();
        }
        ItemStack back = ItemStack.empty();
        HarborId id =
                rt.profile(wearer.getUniqueId()).equipped().get(CosmeticDef.Category.BACKPACK);
        CosmeticDef pack = id == null ? null : rt.cosmetic(id).orElse(null);
        if (pack != null && pack.model() != null && !cosmetics.suppressed(wearer)) {
            back = AccessoryManager.look(pack, dyes.color(wearer.getUniqueId(), pack));
        }
        return new BodyItems(main, off, head, back);
    }

    /** Sends the wearer's outfit (or their real item, when they wear none) to one viewer. */
    private void sendTo(Player viewer, Player wearer) {
        if (!viewer.isOnline() || !wearer.isOnline()) {
            return;
        }
        if (wearer.getPersistentDataContainer().has(NapBody.NAPPING)) {
            return; // napping: the body is invisible and a Mannequin wears the looks
        }
        if (viewer.equals(wearer) && !showsOwn(wearer)) {
            return;
        }
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            // A handheld cosmetic never covers a real off-hand item (shield, map, ...)
            if (wear == CosmeticDef.Wear.OFF_HAND
                    && !wearer.getInventory().getItemInOffHand().isEmpty()) {
                continue;
            }
            if (wear != null) {
                Color dye = dyes.color(wearer.getUniqueId(), def);
                viewer.sendEquipmentChange(
                        wearer,
                        slot(wear),
                        viewer.equals(wearer) ? ownLook(def, wear, dye) : look(def, wear, dye));
            }
        }
    }

    /** Re-sends the wearer's look to everyone tracking them. */
    public void refresh(Player wearer) {
        for (Player viewer : wearer.getTrackedBy()) {
            sendTo(viewer, wearer);
        }
        sendTo(wearer, wearer);
    }

    /**
     * Whether the wearer's own client gets their looks (like HMCCosmetics). Not in spectator mode,
     * nor while they hide their cosmetics from themselves. Creative mode is fine: look items sent
     * back by a creative client are caught in {@link #onCreative}.
     */
    private boolean showsOwn(Player wearer) {
        return rt.settings().accessory().showOwnOutfit()
                && wearer.getGameMode() != GameMode.SPECTATOR
                && !cosmetics.hiddenFromSelf(wearer.getUniqueId());
    }

    private static boolean isLook(@Nullable ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && stack.getPersistentDataContainer().has(LOOK_KEY, PersistentDataType.BYTE);
    }

    /** Inventory-menu slot number of the creative packet → body slot (null for other slots). */
    private static @Nullable EquipmentSlot creativeSlot(int raw) {
        return switch (raw) {
            case 5 -> EquipmentSlot.HEAD;
            case 6 -> EquipmentSlot.CHEST;
            case 7 -> EquipmentSlot.LEGS;
            case 8 -> EquipmentSlot.FEET;
            case 45 -> EquipmentSlot.OFF_HAND;
            default -> null;
        };
    }

    /**
     * A creative client writes its slots back, including the fake looks we sent it. Keep the real
     * item in a body slot (the client keeps showing the look), and never let a look item land in
     * any other slot or be dropped.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCreative(InventoryCreativeEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !isLook(event.getCursor())) {
            return;
        }
        EquipmentSlot slot = creativeSlot(event.getRawSlot());
        if (slot == null) {
            event.setResult(Event.Result.DENY);
            return;
        }
        event.setCursor(player.getEquipment().getItem(slot).clone());
    }

    /** Sends the wearer their own looks again a little later (after the server resynced slots). */
    private void refreshOwnLater(Player wearer, long ticks) {
        var _ = rt.tasks().later(ticks, () -> sendTo(wearer, wearer));
    }

    /** Inventory screens resync the armor slots from the server: send the looks again. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event instanceof InventoryCreativeEvent) {
            return; // the creative client already shows the looks (see onCreative)
        }
        if (event.getWhoClicked() instanceof Player p) {
            refreshOwnLater(p, 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player p) {
            refreshOwnLater(p, 1);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refreshOwnLater(event.getPlayer(), 20);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        refreshOwnLater(event.getPlayer(), 2);
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        refreshOwnLater(event.getPlayer(), 2);
    }

    /** Entering creative or spectator: show the wearer their real items again. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        Player wearer = event.getPlayer();
        var _ =
                rt.tasks()
                        .later(
                                1,
                                () -> {
                                    if (showsOwn(wearer)) {
                                        sendTo(wearer, wearer);
                                        return;
                                    }
                                    for (CosmeticDef def : worn(wearer)) {
                                        CosmeticDef.Wear wear = def.wear();
                                        if (wear != null) {
                                            EquipmentSlot slot = slot(wear);
                                            wearer.sendEquipmentChange(
                                                    wearer,
                                                    slot,
                                                    wearer.getEquipment().getItem(slot));
                                        }
                                    }
                                });
    }

    /** Restores the real item of a slot for everyone tracking the wearer. */
    private void restore(Player wearer, EquipmentSlot slot) {
        ItemStack real = wearer.getEquipment().getItem(slot);
        for (Player viewer : wearer.getTrackedBy()) {
            viewer.sendEquipmentChange(wearer, slot, real);
        }
        wearer.sendEquipmentChange(wearer, slot, real);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof Player wearer) || worn(wearer).isEmpty()) {
            return;
        }
        Player viewer = event.getPlayer();
        var _ = rt.tasks().later(1, () -> sendTo(viewer, wearer));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquipmentChanged(EntityEquipmentChangedEvent event) {
        if (!(event.getEntity() instanceof Player wearer)) {
            return;
        }
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            if (wear != null && event.getEquipmentChanges().containsKey(slot(wear))) {
                var _ = rt.tasks().later(1, () -> refresh(wearer));
                return;
            }
        }
    }

    /** Hiding or showing one's own cosmetics: restore real items or send the looks again. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onFlag(PlayerFlagChangedEvent event) {
        if (!event.flag().equals(CosmeticManager.HIDDEN_FLAG)
                && !event.flag().equals(CosmeticManager.HIDDEN_SELF_FLAG)) {
            return;
        }
        Player wearer = Bukkit.getPlayer(event.player());
        if (wearer == null) {
            return;
        }
        for (CosmeticDef.Category category : WORN) {
            HarborId id = rt.profile(wearer.getUniqueId()).equipped().get(category);
            CosmeticDef def = id == null ? null : rt.cosmetic(id).orElse(null);
            CosmeticDef.Wear wear = def == null ? null : def.wear();
            if (wear != null) {
                restore(wearer, slot(wear));
            }
        }
        refresh(wearer);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(CosmeticEquipEvent event) {
        if (!WORN.contains(event.slot())) {
            return;
        }
        Player wearer = event.getPlayer();
        HarborId previous = event.previous();
        if (previous != null) {
            CosmeticDef old = rt.cosmetic(previous).orElse(null);
            CosmeticDef.Wear wear = old == null ? null : old.wear();
            if (wear != null) {
                restore(wearer, slot(wear));
            }
        }
        refresh(wearer);
    }
}
