package wiki.creeper.harbor.fishing.api;

import org.bukkit.entity.Player;

/**
 * Result card number skin (proposed). Shop registers it in the Bukkit ServicesManager; the HUD card
 * after a catch draws the size digits of {@code player} in the returned skin (Common FxShared
 * {@code CD_*}, 0 = plain digits). Called on the main thread.
 */
@FunctionalInterface
public interface CardSkinProvider {

    /**
     * @return number skin of the player's catch card, 0 for the plain digits
     */
    int cardSkin(Player player);
}
