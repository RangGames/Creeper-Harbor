package wiki.creeper.harbor.core.gui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.ItemModels;

/** Title-only art. Neither window needs decorative inventory items. */
public final class StoragePanels {
    private StoragePanels() {}

    // Scope the synchronous open event to the bag command, including nested opens.
    private static @Nullable Player opening;

    public static boolean available() {
        return ItemModels.available(
                wiki.creeper.harbor.core.api.Harbor.api().content().snapshot(),
                "harbor:ui/storage_panel");
    }

    public static @Nullable InventoryView openBag(Player player) {
        Player previous = opening;
        opening = player;
        try {
            return player.openInventory(player.getEnderChest());
        } finally {
            opening = previous;
        }
    }

    static boolean openingBag(org.bukkit.entity.HumanEntity player, Inventory inventory) {
        return player.equals(opening) && inventory.equals(player.getEnderChest());
    }

    public static int used(Inventory inv) {
        int count = 0;
        for (var item : inv.getStorageContents()) if (item != null && !item.isEmpty()) count++;
        return count;
    }

    private static Component move(float x) {
        return Component.text(GlyphText.space(x)).font(GlyphText.SPACE_FONT);
    }

    private static Component frame(char glyph) {
        return Component.empty()
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none())
                .append(move(-8))
                .append(Component.text(String.valueOf(glyph)).font(Key.key("harbor:storage")))
                .append(move(-169));
    }

    private static Component label(String s, int center, int line, int color) {
        float width = GlyphText.width(Component.text(s));
        float dx = Math.round((center - 8) * 2 - width) / 2f;
        return Component.empty()
                .append(move(dx))
                .append(
                        Component.text(s, TextColor.color(color))
                                .font(Key.key("harbor:inventory/text_" + line)))
                .append(move(-dx - width));
    }

    public static Component bag(int count) {
        return ChestPanel.background(6)
                .append(
                        frame('\ue001')
                                .append(label("개인 가방", 88, 9, PanelCanvas.PAPER))
                                .append(label(count + " / 54", 146, 9, 0x9aefd5)));
    }

    public static Component inspection(String name) {
        String title = name + "의 인벤토리";
        if (GlyphText.width(Component.text(title)) > 160) title = name;
        return frame('\ue002')
                .append(label(title, 88, 9, PanelCanvas.PAPER))
                .append(label("읽기 전용", 133, 31, PanelCanvas.PAPER))
                .append(label("장비 · 보조 손", 51, 121, 0x58351f))
                .append(label("단축 슬롯", 129, 121, 0x58351f));
    }
}
