package wiki.creeper.harbor.core.gui;

import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.fx.FxSettings;

/** Server inventory with a settings plate over the stock six-row player inventory. */
public final class SettingsMenu extends Menu implements BareScreen {
    private static final int[] COLUMNS = {0, 2, 5, 7};

    public static Component backdrop() {
        return PanelCanvas.frame();
    }

    public SettingsMenu(String plate) {
        super(
                Component.text("\ue000\ue006\ue007", NamedTextColor.WHITE)
                        .font(Key.key("harbor:chest"))
                        .shadowColor(ShadowColor.none())
                        .append(backdrop())
                        .append(
                                Component.text(plate, NamedTextColor.WHITE)
                                        .font(Key.key("harbor:settings"))
                                        .shadowColor(ShadowColor.none())),
                6);
    }

    public static String panel(int first) {
        return "\ue000" + (char) first + "\ue001" + (char) (first + 1) + "\ue002";
    }

    private static void buttonArt(StringBuilder art, int col, int id) {
        art.append((char) (0xe003 + col)).append((char) id).append((char) (0xe007 + col));
    }

    public static String shader(
            FxSettings settings, FxSettings.@Nullable Preset preset, int scale) {
        StringBuilder art = new StringBuilder(panel(0xe102));
        var presets = FxSettings.Preset.values();
        for (int i = 0; i < presets.length; i++) {
            if (presets[i] == preset) buttonArt(art, i, 0xe120 + i);
        }
        var options = FxOption.values();
        for (int i = 0; i < options.length; i++) {
            if (settings.active(options[i])) buttonArt(art, i % 4, 0xe124 + i);
        }
        buttonArt(art, 2, 0xe140 + settings.intensity());
        buttonArt(art, 3, 0xe150 + scale);
        return art.toString();
    }

    public static int slot(int index) {
        return index / 4 * 9 + COLUMNS[index % 4];
    }

    public void area(int slot, int width, int height, ItemStack icon, ClickHandler click) {
        if (slot < 0 || width < 1 || height < 1 || slot % 9 + width > 9 || slot / 9 + height > 6)
            throw new IllegalArgumentException("Invalid settings area");
        ItemModels.apply(icon, UiIcons.BLANK);
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int pos = slot + y * 9 + x;
                if (getInventory().getItem(pos) != null)
                    throw new IllegalStateException("Duplicate settings slot " + pos);
                button(pos, icon, click);
            }
    }

    public void link(
            int slot,
            int width,
            int height,
            Material icon,
            String name,
            String tip,
            Runnable action) {
        area(
                slot,
                width,
                height,
                MenuIcons.of(
                        icon,
                        Component.text(name, NamedTextColor.GOLD),
                        List.of(Component.text(tip, NamedTextColor.GRAY))),
                e -> afterClick((org.bukkit.entity.Player) e.getWhoClicked(), action));
    }
}
