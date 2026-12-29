package wiki.creeper.harbor.core.api;

import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Player activity log (the player_log table, proposed API). Core already records sessions, chat,
 * commands, deaths, item drops and pickups, container changes, world changes, every module event
 * relayed through {@link ExternalEvents} and admin actions aimed at a player. Modules call this for
 * extra actions worth tracing (trades, rewards, anything an operator may have to check later).
 *
 * <pre>{@code
 * Harbor.api().playerLog().record(player.getUniqueId(), "fishing", "fishing.trap_harvest",
 *         "trap 3 · 4 fish", player.getLocation());
 * }</pre>
 *
 * <p>Callable from any thread. Entries are buffered and written in batches; a failure is only
 * logged. Values longer than the columns are truncated (category 16, action 64, detail 1024).
 */
public interface PlayerLogService {

    /**
     * Records one action.
     *
     * @param player who did it
     * @param category short group key ({@code session}, {@code chat}, a module ID ...)
     * @param action stable key, {@code <category>.<what>} (e.g. {@code item.drop})
     * @param detail free text
     * @param at where it happened, if it matters (read on the calling thread: pass a copy or call
     *     on the main thread)
     */
    void record(
            UUID player,
            String category,
            String action,
            @Nullable String detail,
            @Nullable Location at);

    default void record(UUID player, String category, String action, @Nullable String detail) {
        record(player, category, action, detail, null);
    }

    /** Store a player-authored chat row together with its room history on the same connection. */
    default void chatInTx(
            java.sql.Connection connection,
            UUID player,
            wiki.creeper.harbor.common.chat.ChatChannel channel,
            String context,
            String message)
            throws java.sql.SQLException {}

    /**
     * Records a game event into the log of every player it names ({@code player} plus {@code
     * buyer}, {@code seller}, {@code members}, {@code participants} in data). Category is the
     * type's first part. Used by Harbor-Web for module events that are logged but not published.
     *
     * @param data JSON-ready values (strings, numbers, booleans, lists, maps)
     */
    default void recordEvent(String type, @Nullable UUID player, Map<String, ?> data) {}

    /**
     * Short item text for a detail: Harbor item ID, or fish species, stars and size (with the
     * unique ID when it has one), or the vanilla material, then {@code x<amount>}.
     */
    default String describe(ItemStack stack) {
        return stack.getType().getKey().getKey() + " x" + stack.getAmount();
    }

    /** When Core is not enabled: does nothing. */
    PlayerLogService NOOP = (player, category, action, detail, at) -> {};
}
