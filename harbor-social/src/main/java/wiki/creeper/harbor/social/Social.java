package wiki.creeper.harbor.social;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * What every part of Harbor-Social shares: the Core API, the main-thread executor, the log and
 * small helpers (name lookups, messages, finishing async work on the main thread).
 */
public final class Social {

    private final HarborApi api;
    private final Executor main;
    private final Logger log;

    public Social(HarborApi api, Executor main, Logger log) {
        this.api = api;
        this.main = main;
        this.log = log;
    }

    public HarborApi api() {
        return api;
    }

    public Executor main() {
        return main;
    }

    public Logger log() {
        return log;
    }

    public SocialBalance balance() {
        return SocialBalance.of(api.content().snapshot().single(Balance.TYPE));
    }

    public void send(Player player, String key, TagResolver... resolvers) {
        api.messages().send(player, key, resolvers);
    }

    /** Sends a message to a player if they are online on this server. */
    public void sendIfOnline(UUID player, String key, TagResolver... resolvers) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            send(p, key, resolvers);
        }
    }

    public static TagResolver name(String value) {
        return Placeholder.unparsed("name", value);
    }

    public static TagResolver text(String key, Object value) {
        return Placeholder.unparsed(key, String.valueOf(value));
    }

    /**
     * Runs {@code then} on the main thread with the result, if the player is still online; on
     * failure logs and tells the player.
     */
    public <T> void then(Player player, CompletableFuture<T> work, Consumer<T> then) {
        var _ =
                work.whenCompleteAsync(
                        (value, error) -> {
                            if (error != null) {
                                log.warn("social: {}", String.valueOf(error.getMessage()), error);
                                if (player.isOnline()) {
                                    send(player, "social.error");
                                }
                                return;
                            }
                            if (player.isOnline()) {
                                then.accept(value);
                            }
                        },
                        main);
    }

    /** Looks a player up by name (any server, offline too) and runs {@code then} if found. */
    public void resolve(Player player, String name, Consumer<PlayerRef> then) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            then.accept(new PlayerRef(online.getUniqueId(), online.getName()));
            return;
        }
        then(
                player,
                api.players().find(name),
                found -> {
                    if (found.isEmpty()) {
                        send(player, "social.unknown_player", name(name));
                    } else {
                        then.accept(found.get());
                    }
                });
    }
}
