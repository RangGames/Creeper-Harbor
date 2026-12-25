package wiki.creeper.harbor.core.gui;

import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.MenuType;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.Harbor;

/**
 * Window panel of chest screens, drawn by the title. The pack's chest texture ({@code
 * generic_54.png}) is transparent so that a {@link BareScreen} can use the tall chest screen with
 * the world showing through; every other chest screen (vanilla chests and barrels, Harbor menus,
 * other plugins) gets the panel back as a glyph of {@code harbor:chest} put before its title.
 */
public final class ChestPanel implements Listener {

    private static final Key FONT = Key.key("harbor", "chest");

    /** Rows of each chest menu type; the glyph of n rows is U+E000 + n. */
    private final Map<MenuType, Integer> rowsByType =
            Map.of(
                    MenuType.GENERIC_9X1, 1,
                    MenuType.GENERIC_9X2, 2,
                    MenuType.GENERIC_9X3, 3,
                    MenuType.GENERIC_9X4, 4,
                    MenuType.GENERIC_9X5, 5,
                    MenuType.GENERIC_9X6, 6);

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getInventory().getHolder(false) instanceof BareScreen) {
            return;
        }
        Integer rows = rowsByType.get(event.getView().getMenuType());
        if (rows == null) {
            return;
        }
        Component title = event.titleOverride();
        if (title == null) {
            title = event.getView().title();
        }
        // Back to the window's left edge (the title starts 8 px in), the panel, back to the title
        if (rows == 6
                && StoragePanels.openingBag(event.getPlayer(), event.getInventory())
                && StoragePanels.available()) {
            event.titleOverride(StoragePanels.bag(StoragePanels.used(event.getInventory())));
            return;
        }
        Component panel = background(rows);
        event.titleOverride(
                MenuArt.decorate(
                        event.getInventory().getHolder(false),
                        rows,
                        title,
                        panel,
                        event.getPlayer() instanceof Player viewer
                                && Harbor.api().fx().enabled(viewer)));
    }

    static Component background(int rows) {
        return Component.text("\uE000" + (char) (0xE000 + rows) + "\uE007", NamedTextColor.WHITE)
                .font(FONT)
                .shadowColor(ShadowColor.none());
    }
}
