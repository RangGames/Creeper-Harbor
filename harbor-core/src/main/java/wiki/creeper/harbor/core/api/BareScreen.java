package wiki.creeper.harbor.core.api;

import org.bukkit.inventory.InventoryHolder;

/**
 * Holder of a chest screen that draws no window: the world shows through and the title carries
 * whatever the screen draws (the job selection screen). The window panel of chest screens is part
 * of their title, see {@code core.gui.ChestPanel}; it is left out for these holders.
 */
public interface BareScreen extends InventoryHolder {}
