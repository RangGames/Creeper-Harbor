package wiki.creeper.harbor.fishing.api;

import org.bukkit.entity.Player;

/**
 * Bobber landing cosmetic (proposed). Shop registers it in the Bukkit ServicesManager; when the
 * bobber of {@code player} lands, Fishing draws the returned shader skin (Common FxShared {@code
 * K_CAST_SKIN} style, {@code CT_*}) on the water instead of the plain ripple rings. Called on the
 * main thread.
 */
@FunctionalInterface
public interface CastSkinProvider {

    /**
     * @return landing skin of the player's bobber, -1 for the default rings
     */
    int castSkin(Player player);
}
