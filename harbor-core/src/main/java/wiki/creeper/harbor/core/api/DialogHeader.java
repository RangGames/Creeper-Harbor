package wiki.creeper.harbor.core.api;

import io.papermc.paper.registry.data.dialog.DialogBase;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextDecoration;

/** Creates dialog bases with centered screen titles and unpadded menu labels. */
@SuppressWarnings("UnstableApiUsage")
public final class DialogHeader {
    // DialogScreen centers the title together with a 10 px gap and a 20 px warning button.
    private static final int WARNING_WIDTH = 10 + 20;
    private static final int MIN_SCREEN_WIDTH = 320;

    // In both vanilla and our pack, an alt space advances 4 px plus 1 px for bold.
    // This also works in the consent dialog, before the server pack is available.
    private static final Component LEFT_SPACE =
            Component.text(" ".repeat(WARNING_WIDTH / 5))
                    .font(Key.key("minecraft", "alt"))
                    .decorate(TextDecoration.BOLD);

    private DialogHeader() {}

    public static DialogBase.Builder builder(Component title) {
        return DialogBase.builder(centered(title)).externalTitle(title);
    }

    static Component centered(Component title) {
        if (title instanceof TextComponent text
                && text.content().isBlank()
                && text.children().isEmpty()) {
            return title;
        }
        // A wider row would grow the header beyond the viewport, anchoring it at x=0.
        // For long in-game headings (e.g. table chat), reclaim unused space on both sides.
        int margin = Math.max(0, (int) ((MIN_SCREEN_WIDTH - GlyphText.width(title)) / 2));
        if (margin >= WARNING_WIDTH) {
            return Component.textOfChildren(LEFT_SPACE, title);
        }
        return Component.textOfChildren(move(margin), title, move(margin - WARNING_WIDTH));
    }

    private static Component move(int pixels) {
        return Component.text(GlyphText.space(pixels)).font(GlyphText.SPACE_FONT);
    }
}
