package wiki.creeper.harbor.fishing.api;

import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.fishing.forge.ForgeRod;

/** Trade guard for a rod holding a seasonal gem. */
public final class SocketedRod {
    private SocketedRod() {}

    public static boolean attached(ItemStack stack, int season) {
        return ForgeRod.socket(stack, season) != 0;
    }
}
