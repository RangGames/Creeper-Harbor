package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.DecorDef;

/**
 * Crafting with decor (proposed). Decor items stay ordinary blocks for vanilla recipes; a result
 * made only from decor (or from earlier crafted decor) is marked as crafted decor: a "부두 장식" lore
 * line and its share of the decor that went in, per item (decor ID → amount, e.g. 6 planks into 4
 * stairs = 1.5 planks per stair). Recipes mixing decor with plain items give nothing, so plain
 * items are never locked into housing.
 *
 * <p>Crafted decor behaves like decor: placed in a plot it is tagged in the chunk PDC, breaking it
 * puts the crafted item into the plot owner's inventory (others return its share to the owner's
 * storage), and leaving the housing world packs the finished item for the next visit.
 */
final class DecorCrafting implements Listener {

    private static final String BLOCK_PREFIX = "crafted|";
    private static final double EPSILON = 1e-6;

    private final WorldKit kit;
    private final HousingManager housing;
    private final DecorManager decor;
    private final DecorPlacement placement;

    DecorCrafting(
            WorldKit kit, HousingManager housing, DecorManager decor, DecorPlacement placement) {
        this.kit = kit;
        this.housing = housing;
        this.decor = decor;
        this.placement = placement;
    }

    // Natural byproducts have no redeemable ingredient value, but must stay in the dock bag.
    private static final String NATURAL = "natural";

    boolean marked(@Nullable ItemStack item) {
        return item != null
                && !item.isEmpty()
                && item.getPersistentDataContainer().has(key(), PersistentDataType.STRING);
    }

    private NamespacedKey key() {
        return kit.key("decor_crafted");
    }

    // ------------------------------------------------------------------ items

    /** Decor share of one crafted decor item (empty if the stack is not crafted decor). */
    Map<HarborId, Double> share(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Map.of();
        }
        String raw = stack.getPersistentDataContainer().get(key(), PersistentDataType.STRING);
        return raw == null ? Map.of() : parse(raw);
    }

    private ItemStack mark(ItemStack stack, Map<HarborId, Double> share) {
        stack.editPersistentDataContainer(
                pdc -> pdc.set(key(), PersistentDataType.STRING, format(share)));
        List<Component> lines = new ArrayList<>();
        ItemLore lore = stack.getData(DataComponentTypes.LORE);
        if (lore != null) {
            lines.addAll(lore.lines());
        }
        lines.add(
                kit.api()
                        .messages()
                        .get("world.decor.lore.crafted")
                        .decoration(TextDecoration.ITALIC, false));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return stack;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepare(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack result = inv.getResult();
        if (result == null || result.isEmpty()) {
            return;
        }
        var matrix = inv.getMatrix();
        if (!usesDecor(matrix)) return;
        if (!(event.getView().getPlayer() instanceof Player player)
                || !DockBag.active(player)
                || !decor.canBuild(player)) {
            inv.setResult(null);
            return;
        }
        inv.setResult(output(matrix, result));
    }

    private boolean usesDecor(ItemStack[] matrix) {
        for (var item : matrix)
            if (item != null && !item.isEmpty() && decor.isDecor(item)) return true;
        return false;
    }

    /** Recheck at take time in case the player moved or lost plot access with the grid open. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTake(CraftItemEvent event) {
        if (!usesDecor(event.getInventory().getMatrix())) return;
        var result = event.getCurrentItem();
        if (!(event.getWhoClicked() instanceof Player player)
                || !DockBag.active(player)
                || !decor.canBuild(player)
                || result == null
                || !decor.isDecor(result)) event.setCancelled(true);
    }

    /** Only a grid consisting entirely of construction items gets a dock result. */
    @Nullable ItemStack output(ItemStack[] matrix, ItemStack result) {
        Map<HarborId, Double> total = new HashMap<>();
        for (ItemStack in : matrix) {
            if (in == null || in.isEmpty()) continue;
            var block = decor.def(in).orElse(null);
            if (block != null) {
                if (block.kind() != DecorDef.Kind.BLOCK || block.block() != null) return null;
                total.merge(block.id(), 1.0, Double::sum);
            } else {
                var share = share(in);
                if (share.isEmpty() && !marked(in)) return null;
                share.forEach((id, v) -> total.merge(id, v, Double::sum));
            }
        }
        if (result.isEmpty() || !usesDecor(matrix)) return null;
        int amount = result.getAmount();
        // A plank made from a harvested log stacks with the same plank from the store.
        var stock = DockMaterials.lookup(kit, result.getType()).orElse(null);
        if (stock != null) return decor.item(stock, amount);
        Map<HarborId, Double> per = new LinkedHashMap<>();
        total.forEach((id, v) -> per.put(id, v / amount));
        return mark(result.clone(), per);
    }

    // Vanilla processing stations otherwise strip the dock marker from their outputs.
    @EventHandler(ignoreCancelled = true)
    public void station(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player p) || !DockBag.active(p)) return;
        switch (event.getInventory().getType()) {
            case STONECUTTER,
                    ANVIL,
                    GRINDSTONE,
                    SMITHING,
                    LOOM,
                    CARTOGRAPHY,
                    FURNACE,
                    SMOKER,
                    BLAST_FURNACE,
                    CRAFTER -> {
                event.setCancelled(true);
                kit.actionBar(p, "world.decor.workbench_only");
            }
            default -> {}
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void automated(org.bukkit.event.block.CrafterCraftEvent event) {
        if (housing.isHousingWorld(event.getBlock().getWorld())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void cook(org.bukkit.event.block.BlockCookEvent event) {
        if (housing.isHousingWorld(event.getBlock().getWorld()) && decor.isDecor(event.getSource()))
            event.setCancelled(true);
    }

    // ------------------------------------------------------------------ blocks

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Map<HarborId, Double> share = share(event.getItemInHand());
        Block block = DockMaterials.anchor(event.getBlockPlaced());
        if (!marked(event.getItemInHand()) || housing.stateAt(block.getLocation()).isEmpty()) {
            return;
        }
        Material placed = block.getBlockData().getPlacementMaterial();
        block.getChunk()
                .getPersistentDataContainer()
                .set(
                        placement.blockKey(block),
                        PersistentDataType.STRING,
                        BLOCK_PREFIX + placed.getKey() + "|" + format(share));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!housing.isHousingWorld(event.getBlock().getWorld())
                || DockMaterials.furnitureCheck(kit, event)) return;
        Block block = DockMaterials.anchor(event.getBlock());
        NamespacedKey key = placement.blockKey(block);
        String raw =
                block.getChunk().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null || !raw.startsWith(BLOCK_PREFIX)) {
            return;
        }
        block.getChunk().getPersistentDataContainer().remove(key);
        String rest = raw.substring(BLOCK_PREFIX.length());
        int bar = rest.indexOf('|');
        Material material = bar < 0 ? null : Material.matchMaterial(rest.substring(0, bar));
        if (material == null) return;
        String value = rest.substring(bar + 1);
        Map<HarborId, Double> share = parse(value);
        if (share.isEmpty() && !NATURAL.equals(value)) return;
        boolean matches = block.getBlockData().getPlacementMaterial() == material;
        if (event.getPlayer().getGameMode() == org.bukkit.GameMode.SURVIVAL) {
            harvest(event, block, matches ? share : Map.of());
            return;
        }
        if (!matches) return;
        event.setDropItems(false);
        Player breaker = event.getPlayer();
        UUID owner =
                housing.stateAt(block.getLocation())
                        .map(p -> p.info.recoveryOwner(breaker.getUniqueId()))
                        .orElse(breaker.getUniqueId());
        int count = DockMaterials.units(block);
        if (owner.equals(breaker.getUniqueId())) {
            decor.give(breaker, mark(ItemStack.of(material, count), share), block.getWorld());
            return;
        }
        share.forEach(
                (id, v) -> {
                    int n = whole(v * count);
                    if (n > 0) {
                        decor.creditAfterWorldSave(block.getWorld(), owner, id, n);
                    }
                });
    }

    // Resolve the loot table once before the block disappears. The anchor stores the tag,
    // but bed loot belongs to the head. Never pay for both the input and its drops.
    void harvest(BlockBreakEvent event, Block block, Map<HarborId, Double> share) {
        if (!event.isDropItems()) return;
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        UUID owner =
                housing.stateAt(block.getLocation()).map(p -> p.info.recoveryOwner(id)).orElse(id);
        Block source =
                block.getBlockData() instanceof org.bukkit.block.data.type.Bed bed
                        ? block.getRelative(bed.getFacing())
                        : block;
        var drops = source.getDrops(player.getInventory().getItemInMainHand());
        event.setDropItems(false);
        event.setExpToDrop(0);
        for (var drop : drops) {
            if (drop.isEmpty()) continue;
            var original =
                    drop.getType() == block.getBlockData().getPlacementMaterial()
                            ? share
                            : Map.<HarborId, Double>of();
            var stock = DockMaterials.lookup(kit, drop.getType()).orElse(null);
            int count = drop.getAmount();
            if (owner.equals(id)) {
                var item = stock == null ? mark(drop, original) : decor.item(stock, count);
                decor.give(player, item, block.getWorld());
            } else if (stock != null) {
                decor.creditAfterWorldSave(block.getWorld(), owner, stock.id(), count);
            } else {
                original.forEach(
                        (key, amount) -> {
                            int n = whole(amount * count);
                            if (n > 0) decor.creditAfterWorldSave(block.getWorld(), owner, key, n);
                        });
            }
        }
    }

    // ------------------------------------------------------------------ format

    /** Whole items in a share total (rounding noise from divisions is ignored). */
    static int whole(double amount) {
        return (int) Math.floor(amount + EPSILON);
    }

    static String format(Map<HarborId, Double> share) {
        if (share.isEmpty()) return NATURAL;
        return share.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(";"));
    }

    static Map<HarborId, Double> parse(String raw) {
        Map<HarborId, Double> out = new LinkedHashMap<>();
        for (String part : raw.split(";", -1)) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0) {
                continue;
            }
            Optional<HarborId> id = HarborId.tryParse(part.substring(0, eq));
            try {
                double v = Double.parseDouble(part.substring(eq + 1));
                if (id.isPresent() && v > 0) {
                    out.put(id.get(), v);
                }
            } catch (NumberFormatException e) {
                // Skip a broken entry
            }
        }
        return out;
    }
}
