package wiki.creeper.harbor.world.ship;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.ShipRecipe;
import wiki.creeper.harbor.world.content.ShipRecipe.Part;
import wiki.creeper.harbor.world.content.ShipRecipe.Stock;

/** The menu and the final charge use the same matcher, including pre-tooltip Harbor materials. */
final class ShipMaterials {
    private ShipMaterials() {}

    static String gold(long amount) {
        return String.format(Locale.ROOT, "%,d", amount);
    }

    private static Component label(WorldKit kit, Part part) {
        return part == Part.CORAL_FRAGMENT
                ? Component.text(kit.itemName(ShipRecipe.CORAL))
                : kit.api().messages().get("world.yard.craft." + part.key());
    }

    private static ShipRecipe.Plan inspect(WorldKit kit, Player player, ShipRecipe recipe) {
        var slots = player.getInventory().getStorageContents();
        List<Stock> stock = new ArrayList<>();
        for (Part part : recipe.parts().keySet()) {
            ItemStack plain =
                    part == Part.CORAL_FRAGMENT
                            ? null
                            : ItemStack.of(Material.valueOf(part.name()));
            for (int i = 0; i < slots.length; i++) {
                ItemStack item = slots[i];
                if (item == null || item.isEmpty()) continue;
                boolean match =
                        plain == null
                                ? kit.itemId(item).filter(ShipRecipe.CORAL::equals).isPresent()
                                : plain.isSimilar(item);
                if (match) stock.add(new Stock(i, part, item.getAmount()));
            }
        }
        return recipe.plan(stock);
    }

    static List<Component> lines(WorldKit kit, Player player, ShipRecipe recipe) {
        var counts = inspect(kit, player, recipe).counts();
        var msg = kit.api().messages();
        List<Component> result = new ArrayList<>();
        for (Part part : Part.values()) {
            int need = recipe.parts().getOrDefault(part, 0);
            if (need == 0) continue;
            int have = counts.getOrDefault(part, 0);
            result.add(
                    msg.get(
                            have >= need ? "world.yard.craft.part" : "world.yard.craft.missing",
                            Placeholder.component("part", label(kit, part)),
                            Placeholder.unparsed("have", String.valueOf(have)),
                            Placeholder.unparsed("need", String.valueOf(need))));
        }
        boolean coral = recipe.parts().containsKey(Part.CORAL_FRAGMENT);
        result.add(msg.get(coral ? "world.yard.craft.metals" : "world.yard.craft.supplies"));
        if (coral) result.add(msg.get("world.yard.craft.reef"));
        return result;
    }

    /** Recount on the main thread after confirmation. Retain the exact items for rollback. */
    static List<ItemStack> take(WorldKit kit, Player player, ShipRecipe recipe) {
        var plan = inspect(kit, player, recipe);
        if (!plan.ready()) {
            recipe.parts()
                    .forEach(
                            (part, count) -> {
                                int missing = count - plan.counts().getOrDefault(part, 0);
                                if (missing > 0)
                                    kit.send(
                                            player,
                                            "world.yard.craft.shortage",
                                            Placeholder.component("part", label(kit, part)),
                                            Placeholder.unparsed(
                                                    "missing", String.valueOf(missing)));
                            });
            return List.of();
        }
        var inv = player.getInventory();
        List<ItemStack> receipt = new ArrayList<>();
        for (Stock take : plan.withdrawals()) {
            ItemStack item = java.util.Objects.requireNonNull(inv.getItem(take.slot()));
            receipt.add(item.asQuantity(take.amount()));
            int left = item.getAmount() - take.amount();
            inv.setItem(take.slot(), left == 0 ? null : item.asQuantity(left));
        }
        return receipt;
    }

    static void refund(WorldKit kit, Player player, List<ItemStack> receipt, MailService mail) {
        for (ItemStack part : receipt) {
            var remaining =
                    player.isOnline()
                            ? player.getInventory().addItem(part.clone()).values()
                            : List.of(part);
            for (ItemStack left : remaining) {
                var _ =
                        mail.sendItem(
                                        player.getUniqueId(),
                                        left,
                                        "ship_return",
                                        "materials:" + UUID.randomUUID())
                                .exceptionally(
                                        failure -> {
                                            kit.log()
                                                    .error(
                                                            "조선소 재료 반환 실패 {}",
                                                            player.getUniqueId(),
                                                            failure);
                                            return null;
                                        });
            }
        }
    }
}
