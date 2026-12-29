package wiki.creeper.harbor.core.gui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.InventoryText;
import wiki.creeper.harbor.core.api.InventoryText.Face;
import wiki.creeper.harbor.core.api.ItemModels;

/** Six-row chest with the fleet or personal dock artwork and invisible hover targets. */
public final class PortMenu extends Menu implements BareScreen {
    public enum Frame {
        FLEET_GUEST(0xe100),
        FLEET_MEMBER(0xe106),
        FLEET_OFFICER(0xe10c),
        DOCK_START(0xe112),
        DOCK_OWNER(0xe118),
        DOCK_GUEST(0xe11e),
        DOCK_BUILDER(0xe124);

        private final int first;

        Frame(int first) {
            this.first = first;
        }
    }

    public PortMenu(Frame frame, String heading, String detail) {
        super(panel(frame, heading, detail), 6);
    }

    // Split the illustration into 198 x 249 texel tiles so each fits a font atlas page.
    static Component panel(Frame frame, String heading, String detail) {
        StringBuilder art = new StringBuilder("\ue000");
        for (int row = 0; row < 2; row++) {
            int first = frame.first + row * 3;
            art.append((char) first)
                    .append('\ue001')
                    .append((char) (first + 1))
                    .append('\ue001')
                    .append((char) (first + 2))
                    .append('\ue002');
        }
        art.append("\ue004\ue003");
        Component title =
                Component.text(art.toString(), NamedTextColor.WHITE)
                        .font(Key.key("harbor:port"))
                        .shadowColor(ShadowColor.none());
        if (!heading.isEmpty()) title = title.append(centered(heading, 0xfff1ca));
        if (!detail.isEmpty())
            title =
                    title.append(
                            centered(detail, frame == Frame.FLEET_GUEST ? 0x48271e : 0x48271f));
        return title;
    }

    public static String heading(String name, String suffix) {
        String tail = "  ·  " + suffix;
        String clean = name.replaceAll("[\\p{Cc}\\p{Co}]", "");
        // Reserve the role and level before shortening the name. Compact labels use the
        // same 8x TTF providers as the inventory, with the port shader positioning the line.
        int available = (int) (136 - Face.COMPACT.width(tail));
        return InventoryText.fit(Face.COMPACT, clean, available) + tail;
    }

    private static Component centered(String text, int rgb) {
        Face face = Face.REGULAR.width(text) <= 136 ? Face.REGULAR : Face.COMPACT;
        String value = InventoryText.fit(face, text, 136);
        Component label =
                Component.text(value, TextColor.color(rgb))
                        .font(
                                face == Face.COMPACT
                                        ? GlyphText.SMALL_FONT
                                        : Key.key("minecraft:default"));
        float width = face.width(value);
        float left = Math.round(160 - width) / 2f;
        return Component.text(GlyphText.space(left))
                .font(GlyphText.SPACE_FONT)
                .append(label)
                .append(Component.text(GlyphText.space(-left - width)).font(GlyphText.SPACE_FONT));
    }

    /** Each slot of a wide or tall button uses the same callback and tooltip. */
    public void area(
            int slot, int width, int height, ItemStack item, @Nullable ClickHandler handler) {
        if (slot < 0 || width < 1 || height < 1 || slot % 9 + width > 9 || slot / 9 + height > 6)
            throw new IllegalArgumentException("Invalid port button");
        ItemModels.apply(item, UiIcons.BLANK);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int index = slot + 9 * row + col;
                if (getInventory().getItem(index) != null)
                    throw new IllegalStateException("Duplicate port slot " + index);
                button(index, item, handler);
            }
        }
    }
}
