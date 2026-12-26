package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Creator identity for the inn. Eating, gifting and quest delivery remain transferable. */
final class MealIdentity {
    private MealIdentity() {}

    static final String CHEF_LABEL = "요리사  ";
    private static final NamespacedKey STARS =
            Objects.requireNonNull(NamespacedKey.fromString("harbor:meal_stars"));
    private static final NamespacedKey CHEF =
            Objects.requireNonNull(NamespacedKey.fromString("harbor:meal_chef"));

    static void mark(ItemStack stack, UUID chef, int stars) {
        stack.editPersistentDataContainer(
                data -> {
                    data.set(STARS, PersistentDataType.INTEGER, stars);
                    data.set(CHEF, PersistentDataType.STRING, chef.toString());
                });
    }

    static int stars(ItemStack stack) {
        var data = stack.getPersistentDataContainer();
        if (!data.has(STARS, PersistentDataType.INTEGER)) return 0;
        int stars = data.getOrDefault(STARS, PersistentDataType.INTEGER, 0);
        return stars >= 1 && stars <= 5 ? stars : 0;
    }

    static boolean cookedBy(ItemStack stack, Player player) {
        var data = stack.getPersistentDataContainer();
        if (data.has(CHEF)) {
            return data.has(CHEF, PersistentDataType.STRING)
                    && player.getUniqueId()
                            .toString()
                            .equals(data.get(CHEF, PersistentDataType.STRING));
        }
        // Earlier versions stored only the exact account name in the generated chef line.
        var lore = stack.getData(DataComponentTypes.LORE);
        if (lore == null) return false;
        boolean found = false;
        for (var line : lore.lines()) {
            String label = PlainTextComponentSerializer.plainText().serialize(line);
            if (!label.startsWith(CHEF_LABEL)) continue;
            if (found || !label.equals(CHEF_LABEL + player.getName())) return false;
            found = true;
        }
        return found;
    }
}
