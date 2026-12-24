package wiki.creeper.harbor.core.api;

import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Extra tags for the chat line format (messages_ko.yml {@code chat.format}, proposed). A module
 * registers a named tag whose value is rendered from the sender on the main thread each time a chat
 * line is formatted (e.g. Shop: the equipped title with its frame, the chat icon). The built-in
 * names {@link #TITLE} and {@link #CHAT_ICON} render empty while no enabled module provides them,
 * so the format can always use them. Registrations of a disabled plugin are dropped.
 */
public interface ChatTags {

    /** Equipped title, framed, with a trailing space (empty if none). */
    String TITLE = "title";

    /** Chat icon glyph with a trailing space (empty if none). */
    String CHAT_ICON = "chat_icon";

    /**
     * Registers (or replaces) the tag {@code <name>}. The provider runs on the main thread and must
     * be cheap (no I/O); return {@link Component#empty()} for nothing.
     *
     * @param name lowercase tag name ({@code [a-z0-9_]+})
     */
    void register(Plugin owner, String name, Function<Player, Component> provider);

    default Component head(Player player) {
        return Component.empty();
    }

    /** Used when Core has not registered the service (tests, disabled feature). */
    ChatTags NOOP = (owner, name, provider) -> {};
}
