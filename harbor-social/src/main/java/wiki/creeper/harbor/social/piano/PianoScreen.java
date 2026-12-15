package wiki.creeper.harbor.social.piano;

import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.inventory.Inventory;
import wiki.creeper.harbor.core.api.BareScreen;

/**
 * An open piano: a six row chest screen whose keys are a picture in the title ({@code harbor:piano}
 * font of the server pack), so it draws its own window instead of the chest panel. The grand piano
 * also plays from the player's inventory slots; the player's items are kept off the screen while it
 * is open ({@link PianoPackets}).
 */
final class PianoScreen implements BareScreen {

    private static final Key FONT = Key.key("harbor", "piano");

    enum Kind {
        /** 36 keys, C3..B5, on the chest slots. */
        BASIC(''),
        /** All 88 keys over chest and inventory slots, with softer and louder buttons. */
        GRAND('');

        private final char glyph;

        Kind(char glyph) {
            this.glyph = glyph;
        }
    }

    private final Kind kind;
    private final UUID piano;
    private final Location origin;
    private final Inventory inventory;
    private double volume;

    PianoScreen(Kind kind, UUID piano, Location origin, double volume) {
        this.kind = kind;
        this.piano = piano;
        this.origin = origin.clone();
        this.volume = volume;
        // Back to the window's left edge (the title starts 8 px in), then the picture
        Component title =
                Component.text("" + kind.glyph + "", NamedTextColor.WHITE)
                        .font(FONT)
                        .shadowColor(ShadowColor.none());
        this.inventory = Bukkit.createInventory(this, 54, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    Kind kind() {
        return kind;
    }

    /** Hitbox entity of the piano being played. */
    UUID piano() {
        return piano;
    }

    /** Where the sound comes from. */
    Location origin() {
        return origin.clone();
    }

    double volume() {
        return volume;
    }

    void volume(double volume) {
        this.volume = volume;
    }

    /** Note of a raw slot, or -1. */
    int note(int slot) {
        return kind == Kind.BASIC ? PianoKeys.basic(slot) : PianoKeys.grand(slot);
    }
}
