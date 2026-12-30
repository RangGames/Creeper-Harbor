package wiki.creeper.harbor.core.api;

import java.time.Instant;
import java.util.Optional;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;

/** Item creation and reading. Used on the main thread. */
public interface ItemService {

    static TextColor statColor(double value, double base) {
        if (Math.abs(value - base) < 1e-8) return NamedTextColor.WHITE;
        return value > base ? NamedTextColor.YELLOW : TextColor.color(0xd3d3d3);
    }

    boolean refreshWeapon(ItemStack stack);

    ItemStack create(ItemDef def, int amount);

    /**
     * Creates a fish item. ★5, legendary and mythic fish get a unique ID recorded in fish_ledger
     * (asynchronously).
     *
     * @param sizeCm size (stored to one decimal place)
     */
    ItemStack createFish(
            FishDef def, double sizeCm, Quality quality, PlayerRef catcher, Instant caughtAt);

    /** The caller commits the ledger row and delivery together. */
    default ItemStack createYoonseul(
            FishDef def, double sizeCm, Quality quality, PlayerRef catcher, Instant caughtAt) {
        throw new UnsupportedOperationException();
    }

    /** Empty Optional if not a Harbor item. Old format versions are read as the new format. */
    Optional<HarborItem> read(ItemStack stack);

    /**
     * If the item uses an old format version, rewrites custom_data to the new format. True if
     * rewritten.
     */
    boolean upgrade(ItemStack stack);
}
