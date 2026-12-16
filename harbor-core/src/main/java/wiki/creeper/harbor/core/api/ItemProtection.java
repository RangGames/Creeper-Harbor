package wiki.creeper.harbor.core.api;

import java.util.Objects;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;

/** Shared lock bit. Economy owns the toggle, other modules only read it. */
public final class ItemProtection {
    public static final NamespacedKey LOCK =
            Objects.requireNonNull(NamespacedKey.fromString("harbor:item_locked"));

    private ItemProtection() {}

    public static boolean locked(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Byte value = stack.getPersistentDataContainer().get(LOCK, PersistentDataType.BYTE);
        return value != null && value == 1;
    }
}
