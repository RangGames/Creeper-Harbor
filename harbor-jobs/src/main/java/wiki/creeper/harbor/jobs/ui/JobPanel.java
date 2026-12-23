package wiki.creeper.harbor.jobs.ui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.UiIcons;

/** The original chest draws the inventory, our 176 x 127 panel covers its upper six rows. */
final class JobPanel extends Menu implements BareScreen {
    JobPanel(JobArt art) {
        super(
                Component.text("\ue000\ue006\ue007", NamedTextColor.WHITE)
                        .font(Key.key("harbor:chest"))
                        .shadowColor(ShadowColor.none())
                        .append(wiki.creeper.harbor.core.gui.SettingsMenu.backdrop())
                        .append(
                                Component.text(art.glyphs(), NamedTextColor.WHITE)
                                        .font(Key.key("harbor:jobs"))
                                        .shadowColor(ShadowColor.none())),
                6);
    }

    static int[] slots(int first, int width, int height) {
        if (first < 0 || width < 1 || height < 1 || first % 9 + width > 9 || first / 9 + height > 6)
            throw new IllegalArgumentException("Invalid job menu area");
        int[] slots = new int[width * height];
        for (int i = 0; i < slots.length; i++) slots[i] = first + i / width * 9 + i % width;
        return slots;
    }

    void area(int first, int width, int height, ItemStack item, @Nullable ClickHandler handler) {
        ItemModels.apply(item, UiIcons.BLANK);
        for (int index : slots(first, width, height)) {
            if (getInventory().getItem(index) != null)
                throw new IllegalStateException("Duplicate job slot " + index);
            button(index, item, handler);
        }
    }

    void command(Player player, int slot, int width, int height, ItemStack item, String command) {
        area(
                slot,
                width,
                height,
                item,
                e ->
                        afterClick(
                                player,
                                () -> {
                                    player.closeInventory();
                                    player.performCommand(command);
                                }));
    }
}
