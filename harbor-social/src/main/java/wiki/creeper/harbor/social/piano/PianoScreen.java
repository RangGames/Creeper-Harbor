package wiki.creeper.harbor.social.piano;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicIntegerArray;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * An open piano: a six row chest screen whose keys are a picture in the title ({@code harbor:piano}
 * font of the server pack), so it draws its own window instead of the chest panel. The grand piano
 * also plays from the player's inventory slots; the player's items are kept off the screen while it
 * is open ({@link PianoPackets}).
 */
final class PianoScreen implements BareScreen {

    static final String LIGHT = "harbor:ui/piano_light";
    private final AtomicIntegerArray lights = new AtomicIntegerArray(90);
    private int strike;
    private @Nullable BukkitTask metronome;
    private int beat;

    void startBeat(Tasks tasks, Player player, int bpm) {
        metronome =
                tasks.timer(
                        1,
                        1200 / bpm,
                        () -> {
                            if (!player.isOnline()
                                    || player.getOpenInventory().getTopInventory().getHolder(false)
                                            != this) {
                                stopBeat();
                                return;
                            }
                            boolean accent = beat++ % 4 == 0;
                            player.playSound(
                                    Sound.sound(
                                            Key.key("minecraft", "block.note_block.hat"),
                                            Sound.Source.RECORD,
                                            accent ? 0.35f : 0.2f,
                                            accent ? 1.6f : 1f));
                        });
    }

    void stopBeat() {
        if (metronome != null) metronome.cancel();
        metronome = null;
    }

    final boolean practice;
    final boolean concert;

    int light(int slot) {
        lights.set(slot, ++strike);
        return strike;
    }

    boolean clear(int slot, int token) {
        return lights.compareAndSet(slot, token, 0);
    }

    boolean lit(int slot) {
        return slot >= 0 && slot < lights.length() && lights.get(slot) != 0;
    }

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

    PianoScreen(
            Kind kind,
            UUID piano,
            Location origin,
            double volume,
            boolean practice,
            boolean concert,
            boolean animated) {
        this.practice = practice;
        this.concert = concert;
        this.kind = kind;
        this.piano = piano;
        this.origin = origin.clone();
        this.volume = volume;
        // Back to the window's left edge (the title starts 8 px in), then the picture
        Component title =
                Component.text(
                                "" + kind.glyph + "",
                                animated ? TextColor.color(0xfffdfa) : NamedTextColor.WHITE)
                        .font(Key.key("harbor", concert ? "concert" : "piano"))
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
