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

    static Component decorate(
            @Nullable InventoryHolder holder,
            int rows,
            Component title,
            Component vanilla,
            boolean animated) {
        if (holder == null) return Component.empty().append(vanilla).append(title);
        if (holder instanceof ChoiceMenu menu) return menu.decorate(title);
        String name = holder.getClass().getName();
        if (!name.startsWith("wiki.creeper.harbor."))
            return Component.empty().append(vanilla).append(title);
        String key =
                holder instanceof Menu m
                        ? m.artworkKey()
                        : name.substring(name.lastIndexOf('.') + 1);
        Integer index = SCREENS.get(key);
        if (index == null) return Component.empty().append(vanilla).append(title);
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
