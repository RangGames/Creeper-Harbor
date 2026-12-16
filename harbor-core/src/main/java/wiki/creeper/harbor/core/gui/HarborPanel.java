package wiki.creeper.harbor.core.gui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;

/** Illustrated upper panels. The ordinary chest panel still supplies the player inventory. */
public enum HarborPanel {
    CATCH('\ue001'),
    MARKET('\ue002'),
    SOCIAL('\ue003'),
    LOG('\ue004'),
    CHART('\ue005');

    private final char glyph;

    HarborPanel(char glyph) {
        this.glyph = glyph;
    }

    public Component title(Component caption) {
        Component art =
                Component.text("\ue000" + glyph + "\ue007", NamedTextColor.WHITE)
                        .font(Key.key("harbor", "harbor_panels"))
                        .shadowColor(ShadowColor.none());
        return Component.empty().append(art).append(caption.colorIfAbsent(NamedTextColor.WHITE));
    }
}
