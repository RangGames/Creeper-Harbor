package wiki.creeper.harbor.world.housing;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.DecorDef;

/** Console-only smoke check. Does not spawn entities, touch a player or write a ledger entry. */
record DockCheck(WorldKit kit, DecorManager decor, DecorCrafting crafting) {
    String run() {
        int blocks = 0;
        int glass = 0;
        for (var def : kit.api().content().snapshot().all(DecorDef.TYPE).values()) {
            if (def.kind() != DecorDef.Kind.BLOCK || def.material() == null) continue;
            ItemStack item = decor.item(def, def.amount());
            if (item.getAmount() > item.getMaxStackSize()
                    || !decor.def(item).filter(def::equals).isPresent()
                    || !DockMaterials.lookup(kit, item.getType()).filter(def::equals).isPresent())
                return "Dock check failed: " + def.id();
            var preview = wiki.creeper.harbor.core.gui.UiIcons.style(decor.preview(def), 0);
            if (preview.getType() != item.getType()
                    || preview.isDataOverridden(
                            io.papermc.paper.datacomponent.DataComponentTypes.ITEM_MODEL))
                return "Dock check failed: preview " + def.id();
            if (preview.getType().name().endsWith("_STAINED_GLASS")) glass++;
            blocks++;
        }
        for (Material wood :
                List.of(Material.JUNGLE_LOG, Material.SPRUCE_LOG, Material.CHERRY_LOG)) {
            var log = decor.item(DockMaterials.lookup(kit, wood).orElseThrow(), 1);
            var planks = craft(log);
            if (planks.getAmount() != 4
                    || !planks.isSimilar(
                            decor.item(
                                    DockMaterials.lookup(kit, planks.getType()).orElseThrow(), 1)))
                return "Dock check failed: " + wood;
            var empty = ItemStack.empty();
            var table = craft(planks, planks, empty, planks, planks);
            if (table.getType() != Material.CRAFTING_TABLE || table.getAmount() != 1)
                return "Dock check failed: table";
            var stairs = craft(planks, empty, empty, planks, planks, empty, planks, planks, planks);
            if (!stairs.getType().name().endsWith("_STAIRS") || stairs.getAmount() != 4)
                return "Dock check failed: stairs";
            var sticks = craft(planks, empty, empty, planks);
            if (sticks.getType() != Material.STICK || sticks.getAmount() != 4)
                return "Dock check failed: sticks";
            var fence = craft(planks, sticks, planks, planks, sticks, planks);
            if (!fence.getType().name().endsWith("_FENCE") || fence.getAmount() != 3)
                return "Dock check failed: fence";
            var data = ItemStack.of(Material.PAPER).getItemMeta().getPersistentDataContainer();
            var normal = ItemStack.of(Material.FISHING_ROD);
            var check = new ItemStack[] {stairs.asQuantity(63), null, normal};
            var first = check[0];
            if (DockBag.pack(check, 1, stairs.asQuantity(2))
                    || !first.equals(check[0])
                    || check[1] != null) return "Dock check failed: full inventory mutated";
            if (!DockBag.pack(check, 2, stairs.asQuantity(2))
                    || check[0].getAmount() != 64
                    || check[1].getAmount() != 1
                    || !normal.equals(check[2])
                    || first.getAmount() != 63) return "Dock check failed: purchase packing";
            var dock = DockBag.exchange(data, new ItemStack[] {normal}, 0, true);
            dock.items()[0] = stairs;
            var back = DockBag.exchange(data, dock.items(), 0, false);
            if (!normal.equals(back.items()[0])) return "Dock check failed: normal inventory";
            var resume = DockBag.exchange(data, back.items(), 0, true);
            if (!stairs.equals(resume.items()[0])) return "Dock check failed: restored stairs";
            if (crafting.output(
                            new ItemStack[] {planks, ItemStack.of(planks.getType())},
                            ItemStack.of(Material.STICK, 4))
                    != null) return "Dock check failed: mixed bag";
        }
        return "Dock check PASS blocks="
                + blocks
                + " glass="
                + glass
                + " logTypes=3 recipes=15 mixedRejected=3 bagRoundTrips=3 purchasePacking=3";
    }

    ItemStack craft(ItemStack... ingredients) {
        ItemStack[] grid = new ItemStack[9];
        Arrays.setAll(
                grid,
                i ->
                        i < ingredients.length && !ingredients[i].isEmpty()
                                ? ingredients[i].asOne()
                                : ItemStack.empty());
        var recipe =
                Objects.requireNonNull(
                        Bukkit.getCraftingRecipe(grid, Bukkit.getWorlds().getFirst()),
                        "Missing dock recipe");
        var result =
                Objects.requireNonNull(crafting.output(grid, recipe.getResult()), "No dock result");
        var restored = ItemStack.deserializeBytes(result.serializeAsBytes());
        if (!decor.isDecor(restored) || !restored.equals(result))
            throw new IllegalStateException("Dock item round trip failed");
        return restored;
    }
}
