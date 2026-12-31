package wiki.creeper.harbor.core.api;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Dialog screen wrapper. The Paper Dialog API is experimental, so it is hidden behind this
 * interface; if the API changes, only Core needs fixing.
 */
public interface Dialogs {
    /** For fast command dialogs, show the screen after Paper activates its button callbacks. */
    default Dialogs afterRegistration() {
        return this;
    }

    /** Observe actual presentation, excluding a buffered screen superseded before the next tick. */
    default Dialogs onShown(Runnable action) {
        return this;
    }

    /**
     * Reserve a pending screen before an asynchronous read. Check the result on the main thread.
     */
    default BooleanSupplier reserve(Player player) {
        return player::isOnline;
    }

    /** Notice screen (a single confirm button). */
    void notice(Player player, Component title, List<Component> body);

    /**
     * Notice screen whose button leads somewhere (proposed), e.g. back to the menu the notice was
     * opened from. {@code pressed} runs on the main thread when the button is pressed; closing with
     * ESC runs nothing (the client does not report it).
     *
     * @param button the button's label
     */
    default void notice(
            Player player,
            Component title,
            List<Component> body,
            Component button,
            Runnable pressed) {
        notice(player, title, body);
    }

    /**
     * Yes/no screen. The pressed button's result arrives on the main thread (closing with ESC
     * yields no result).
     */
    void confirm(
            Player player,
            Component title,
            List<Component> body,
            Component yes,
            Component no,
            Consumer<Boolean> result);

    /** One option. */
    record Choice(Component label, Component tooltip, boolean footer) {
        public Choice(Component label, Component tooltip) {
            this(label, tooltip, false);
        }
    }

    /**
     * Screen for choosing one of several options (e.g. choosing a second job branch). The chosen
     * index (from 0) arrives on the main thread.
     *
     * @param columns number of buttons per row
     */
    void choose(
            Player player,
            Component title,
            List<Component> body,
            List<Choice> choices,
            int columns,
            Consumer<Integer> result);

    /**
     * {@link #choose} with wider buttons (proposed, e.g. /설정 rows that name an option and its
     * cost).
     *
     * @param buttonWidth button width in GUI pixels (1..1024, Minecraft default 150)
     */
    default void choose(
            Player player,
            Component title,
            List<Component> body,
            List<Choice> choices,
            int columns,
            int buttonWidth,
            Consumer<Integer> result) {
        choose(player, title, body, choices, columns, result);
    }

    /**
     * Text input screen (proposed, e.g. quest editor). On confirm, the input (trimmed) arrives on
     * the main thread. Cancel or ESC yields no result.
     *
     * @param initial initial value to prefill
     * @param maxLength maximum number of characters
     * @param multiline multi-line input (line breaks are kept as is)
     */
    void input(
            Player player,
            Component title,
            List<Component> body,
            Component label,
            String initial,
            int maxLength,
            boolean multiline,
            Component confirm,
            Component cancel,
            Consumer<String> result);

    /** Return to the originating screen on explicit cancellation. ESC still closes the dialog. */
    default void input(
            Player player,
            Component title,
            List<Component> body,
            Component label,
            String initial,
            int maxLength,
            boolean multiline,
            Component confirm,
            Component cancel,
            Consumer<String> result,
            Runnable cancelled) {
        input(player, title, body, label, initial, maxLength, multiline, confirm, cancel, result);
    }
}
