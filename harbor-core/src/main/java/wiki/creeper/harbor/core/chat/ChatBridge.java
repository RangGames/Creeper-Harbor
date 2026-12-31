package wiki.creeper.harbor.core.chat;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.ChatMessage;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.api.Ui;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Cross-server chat (docs 20 1.4 chat path). Cancelling signed chat on the proxy disconnects the
 * player, so the backend cancels the chat and sends a ChatMessage to the proxy. If Redis is down,
 * chat is not cancelled and stays visible only on this server (switches back automatically once it
 * recovers).
 *
 * <p>Chat line format (proposed): messages_ko.yml {@code chat.format}/{@code chat.party_format} are
 * rendered on this server (from the sender's perspective, including PlaceholderAPI {@code %…%},
 * {@code <glyph:…>} and the sender's {@code <head>} from {@link ChatHeads}) and sent along to the
 * proxy. Only the message slot is left empty, and the proxy fills in the profanity-filtered
 * message. Without the key, the proxy's harbor-proxy.yml chat.format is used. Most PlaceholderAPI
 * expansions are not thread-safe, so the format is rendered on the main thread (the chat event is
 * async, so it goes out one tick later). Modules add tags such as {@code <title>} and {@code
 * <chat_icon>} through {@link ChatTagRegistry}.
 */
public final class ChatBridge implements Listener {

    private static final String PARTY_PREFIX = "!";

    private final InfraConfig infra;
    private final Redis redis;
    private final MessageBus bus;
    private final Supplier<ContentSnapshot> content;
    private final Ui ui;
    private final PlaceholderApiHook papi;
    private final ChatHeads heads;
    private final ChatTagRegistry tags;
    private final Tasks tasks;
    private final wiki.creeper.harbor.core.party.NetworkParties parties;

    public ChatBridge(
            InfraConfig infra,
            Redis redis,
            MessageBus bus,
            Supplier<ContentSnapshot> content,
            Ui ui,
            PlaceholderApiHook papi,
            ChatHeads heads,
            ChatTagRegistry tags,
            Tasks tasks,
            wiki.creeper.harbor.core.party.NetworkParties parties) {
        this.parties = parties;
        this.infra = infra;
        this.redis = redis;
        this.bus = bus;
        this.content = content;
        this.ui = ui;
        this.papi = papi;
        this.heads = heads;
        this.tags = tags;
        this.tasks = tasks;
    }

    // Reserve private prefixes before Sora Talk and table chat can consume the line.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPartyChat(AsyncChatEvent event) {
        String raw = PlainTextComponentSerializer.plainText().serialize(event.originalMessage());
        if (raw.startsWith(PARTY_PREFIX)) dispatch(event, raw);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!redis.isConnected()) return;
        dispatch(event, PlainTextComponentSerializer.plainText().serialize(event.message()));
    }

    private void dispatch(AsyncChatEvent event, String text) {
        event.setCancelled(true);
        Player player = event.getPlayer();
        var _ =
                tasks.sync(
                        () -> {
                            try {
                                send(player, text);
                            } catch (RuntimeException | LinkageError ex) {
                                failed(player, ex);
                            }
                        });
    }

    private void send(Player player, String raw) {
        if (!player.isOnline()) {
            return;
        }
        if (raw.startsWith(PARTY_PREFIX)) {
            party(player, raw.substring(PARTY_PREFIX.length()).strip());
            return;
        }
        relay(player, raw, "global", List.of());
    }

    /** A private message must never fall back to public chat. */
    public void party(Player player, String text) {
        party(player, text, null);
    }

    public void party(Player player, String text, @Nullable Party expected) {
        if (text.isBlank()) {
            Harbor.api().messages().send(player, "boss.party.usage_chat");
            return;
        }
        if (!player.hasPermission("harbor.party")) {
            Harbor.api().messages().send(player, "boss.party.denied");
            return;
        }
        parties.chat(player, expected, members -> relay(player, text, "party", members));
    }

    void whisper(Player player, String text, UUID target) {
        relay(player, text, "whisper", List.of(target));
    }

    void broadcast(Player player, String text, boolean local) {
        relay(player, text, local ? "server" : "global", List.of());
    }

    private void relay(Player player, String text, String channel, List<UUID> recipients) {
        var settings = content.get().single(wiki.creeper.harbor.common.content.type.Balance.TYPE);
        boolean audit =
                settings.bool("player_log.enabled", true) && settings.bool("player_log.chat", true);
        var _ =
                bus.publishChecked(
                                ProxyMessages.toProxy(ChatMessage.class),
                                new ChatMessage(
                                        player.getUniqueId(),
                                        player.getName(),
                                        infra.serverId(),
                                        channel,
                                        text,
                                        recipients,
                                        channel.equals("whisper")
                                                ? null
                                                : format(
                                                        player,
                                                        switch (channel) {
                                                            case "party" -> "chat.party_format";
                                                            case "server" -> "chat.server_format";
                                                            default -> "chat.format";
                                                        }),
                                        player.hasPermission("harbor.admin"),
                                        audit))
                        .orTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (count, error) -> {
                                    if (error != null || count == null || count == 0L)
                                        failed(player, error);
                                },
                                tasks.main());
    }

    private static void failed(Player player, @Nullable Throwable error) {
        org.bukkit.Bukkit.getLogger()
                .log(java.util.logging.Level.WARNING, "Harbor chat relay unavailable", error);
        if (player.isOnline()) Harbor.api().messages().send(player, "chat.delivery_failed");
    }

    /** Adventure JSON of the format key rendered for this player (null if the key is missing). */
    private @Nullable String format(Player player, String key) {
        try {
            Optional<String> template = content.get().single(Messages.TYPE).get(key);
            if (template.isEmpty()) {
                return null;
            }
            PlaceholderApiHook.Applied applied = papi.apply(player, template.get());
            Component line =
                    MiniMessage.miniMessage()
                            .deserialize(
                                    applied.template(),
                                    applied.resolver(),
                                    ui.glyphs(),
                                    Placeholder.unparsed("name", player.getName()),
                                    heads.tag(player),
                                    tags.resolver(player),
                                    Placeholder.component("display_name", player.displayName()),
                                    Placeholder.unparsed("server", infra.serverId()),
                                    Placeholder.unparsed("message", ProxyMessages.MESSAGE_SLOT));
            return GsonComponentSerializer.gson().serialize(line);
        } catch (RuntimeException | LinkageError e) {
            org.bukkit.Bukkit.getLogger()
                    .log(java.util.logging.Level.WARNING, "Harbor chat decoration unavailable", e);
            return null; // on a format error, fall back to the proxy's default format
        }
    }
}
