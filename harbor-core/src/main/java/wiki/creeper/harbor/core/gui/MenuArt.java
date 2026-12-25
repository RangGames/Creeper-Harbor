package wiki.creeper.harbor.core.gui;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jspecify.annotations.Nullable;

/** The bitmap order is shared with models-src/ui/menu_art.py. */
final class MenuArt {
    private static final Map<String, Integer> SCREENS = screens();

    private MenuArt() {}

    private static Map<String, Integer> screens() {
        try (var stream = MenuArt.class.getResourceAsStream("/harbor-menu-art.txt")) {
            if (stream == null) return Map.of();
            Map<String, Integer> index = new HashMap<>();
            for (String line :
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                String key = line.split(" ", 2)[0];
                if (index.put(key, index.size()) != null) throw new IllegalStateException(key);
            }
            return Map.copyOf(index);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static boolean illustrated(String key) {
        return SCREENS.containsKey(key);
    }

    /** Keep the chest frame and player inventory. Only occupied menu slots get a button. */
    static Component paper(Inventory inventory, Component title, Component vanilla) {
        int size = inventory.getSize();
        StringBuilder layer =
                new StringBuilder()
                        .append('\ue000')
                        .append((char) (0xe100 + size / 9))
                        .append('\ue001');
        for (int slot = 0; slot < size; slot++) {
            var item = inventory.getItem(slot);
            if (item == null || item.isEmpty()) continue;
            int column = slot % 9;
            int row = slot / 9;
            int style =
                    Boolean.TRUE.equals(
                                    item.getData(
                                            io.papermc.paper.datacomponent.DataComponentTypes
                                                    .ENCHANTMENT_GLINT_OVERRIDE))
                            ? 2
                            : size >= 27 && slot >= size - 9 ? 1 : 0;
            layer.append((char) (0xe010 + column))
                    .append((char) (0xe200 + row * 3 + style))
                    .append((char) (0xe020 + column));
        }
        Component inset =
                Component.text(layer.toString(), NamedTextColor.WHITE)
                        .font(Key.key("harbor", "paper_menu"))
                        .shadowColor(ShadowColor.none());
        return Component.empty()
                .append(vanilla)
                .append(inset)
                .append(
                        title.colorIfAbsent(TextColor.color(0x4a3828))
                                .shadowColor(ShadowColor.none()));
    }

    static Component decorate(
            @Nullable InventoryHolder holder,
            int rows,
            Component title,
            Component vanilla,
            boolean animated) {
        if (holder == null) return Component.empty().append(vanilla).append(title);
        var board = BoardPanel.render(holder, title);
        if (board != null) return Component.empty().append(vanilla).append(board);
        InventoryPage page =
                holder instanceof Menu m
                        ? m.layout()
                        : InventoryPage.lookup(
                                holder.getClass()
                                        .getName()
                                        .substring(
                                                holder.getClass().getName().lastIndexOf('.') + 1));
        if (page != null
                && holder.getClass().getName().startsWith("wiki.creeper.harbor.")
                && PanelCanvas.available()) {
            Component skin =
                    holder instanceof Menu m
                            ? m.illustratedTitle(page)
                            : InventoryPanels.render(page, holder.getInventory(), title);
            return Component.empty().append(vanilla).append(skin);
        }
        if (holder instanceof ChoiceMenu menu) return paper(menu.getInventory(), title, vanilla);
        String name = holder.getClass().getName();
        if (!name.startsWith("wiki.creeper.harbor."))
            return Component.empty().append(vanilla).append(title);
        String key =
                holder instanceof Menu m
                        ? m.artworkKey()
                        : name.substring(name.lastIndexOf('.') + 1);
        // The wardrobe font already includes the chest and the player inventory.
        if ((key.equals("ShopMenus#openWardrobeHub") || key.equals("ShopMenus#openWardrobeList"))
                && Key.key("harbor", "wardrobe").equals(title.font())) return title;
        Integer index = SCREENS.get(key);
        if (index == null) return Component.empty().append(vanilla).append(title);
        // Maps and the calendar carry additional glyphs anchored to their illustrated frames.
        if (!key.equals("HarborGuide#open")
                && !key.equals("FishingPlayerCommands#summary")
                && !key.equals("WorldCommands#openChart")
                && !key.equals("EventCalendarMenu$View#month")) {
            return paper(holder.getInventory(), title, vanilla);
        }
        char glyph = (char) (0xE100 + (rows - 1) * 128 + index);
        // Only the upper illustration receives the shimmer marker used by text.vsh.
        Component art =
                Component.empty()
                        .font(Key.key("harbor", "menu_art"))
                        .shadowColor(ShadowColor.none())
                        .append(
                                Component.text(
                                        "\ue000" + glyph + "\ue007",
                                        animated
                                                ? TextColor.color(0xfffdfa)
                                                : NamedTextColor.WHITE))
                        .append(
                                Component.text(
                                        "\ue000" + (char) (0xe010 + rows) + "\ue007",
                                        NamedTextColor.WHITE));
        return Component.empty().append(art).append(title.colorIfAbsent(NamedTextColor.WHITE));
    }
}
