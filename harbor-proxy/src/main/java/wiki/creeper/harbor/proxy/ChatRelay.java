package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.chat.ChatChannel;
import wiki.creeper.harbor.common.chat.WordFilter;
import wiki.creeper.harbor.common.db.PlayerLogBuffer;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.ChatMessage;
import wiki.creeper.harbor.common.redis.Channels;
import wiki.creeper.harbor.common.redis.MessageBus;

/**
 * Cross-server chat, whisper and announcement delivery (docs 20 1.4). When a backend Core cancels
 * chat and sends a ChatMessage, the proxy checks MUTE sanctions → spam check → banned-word
 * replacement → picks recipients → delivers as a system message. Announcements (harbor:announce)
 * are subscribed only by the proxy and sent to everyone exactly once.
 *
 * <p>Party channel: Core owns membership and computes the private audience. The requesting backend
 * puts party members into recipients via Core api PartyService, and the proxy delivers to those
 * people regardless of server (including the sender, deduplicated).
 */
final class ChatRelay {

    /** Per-sender spam check state. */
    static final class SenderState {
        String lastMessage = "";
        int repeats;
        final Deque<Instant> recent = new ArrayDeque<>();
        Instant blockedUntil = Instant.EPOCH;
    }

    private final ProxyServer proxy;
    private final ProxyConfig config;
    private final ProxyText text;
    private final SanctionService sanctions;
    private final Map<UUID, SenderState> senders = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> lastWhisper = new ConcurrentHashMap<>();
    private final WordFilter words;

    private final PlayerLogBuffer audit;

    ChatRelay(
            ProxyServer proxy,
            ProxyConfig config,
            ProxyText text,
            SanctionService sanctions,
            PlayerLogBuffer audit) {
        this.audit = audit;
        this.proxy = proxy;
        this.config = config;
        this.text = text;
        this.sanctions = sanctions;
        this.words = WordFilter.of(config.chat().bannedWords());
    }

    void start(MessageBus bus) {
        bus.subscribe(
                ProxyMessages.toProxy(ChatMessage.class), envelope -> deliver(envelope.payload()));
        bus.subscribe(
                Channels.ANNOUNCEMENTS,
                envelope -> {
                    Component message =
                            MiniMessage.miniMessage().deserialize(envelope.payload().message());
                    proxy.getAllPlayers().forEach(p -> p.sendMessage(message));
                });
    }

    // No default broadcast. New private channel types must be handled explicitly.
    static @Nullable ChatChannel channel(String key) {
        return switch (key) {
            case "global" -> ChatChannel.GLOBAL;
            case "server" -> ChatChannel.SERVER;
            case "party" -> ChatChannel.PARTY;
            case "whisper" -> ChatChannel.WHISPER;
            default -> null;
        };
    }

    private boolean record(ChatMessage chat, ChatChannel type, String context) {
        if (!chat.audit()) return true;
        if (audit.offer(
                type.entry(chat.sender(), chat.server(), context, chat.message()),
                config.chat().logLimit())) return true;
        proxy.getPlayer(chat.sender()).ifPresent(p -> p.sendMessage(text.get("chat.unavailable")));
        return false;
    }

    void deliver(ChatMessage chat) {
        ChatChannel type = channel(chat.channel());
        if (type == null || chat.message().isBlank()) return;
        String audience =
                switch (type) {
                    case PARTY, WHISPER -> " recipients=" + new LinkedHashSet<>(chat.recipients());
                    default -> "";
                };
        if (sanctions.blockIfMuted(chat.sender())) {
            record(chat, type, "status=muted" + audience);
            return;
        }
        if (!allow(chat.sender(), chat.message())) {
            record(chat, type, "status=spam" + audience);
            if (!chat.suppressSpamWarning()) {
                proxy.getPlayer(chat.sender())
                        .ifPresent(p -> p.sendMessage(text.get("chat.blocked")));
            }
            return;
        }
        if (type == ChatChannel.WHISPER) {
            sendWhisper(chat);
            return;
        }
        String clean = filter(chat.message());
        if (!record(chat, type, "status=accepted" + audience)) return;
        switch (type) {
            case PARTY -> {
                Component drawn = drawn(chat, clean);
                Component line =
                        drawn != null
                                ? drawn
                                : text.get(
                                        "chat.party_format",
                                        Placeholder.unparsed("server", chat.server()),
                                        Placeholder.unparsed("name", chat.senderName()),
                                        Placeholder.unparsed("message", clean));
                Set<UUID> to = new LinkedHashSet<>(chat.recipients());
                to.add(chat.sender());
                to.forEach(uuid -> proxy.getPlayer(uuid).ifPresent(p -> p.sendMessage(line)));
            }
            case SERVER -> {
                Component line = format(chat, clean);
                proxy.getServer(chat.server())
                        .ifPresent(s -> s.getPlayersConnected().forEach(p -> p.sendMessage(line)));
            }
            case GLOBAL -> {
                Component line = format(chat, clean);
                proxy.getAllPlayers().forEach(p -> p.sendMessage(line));
            }
            default -> {
                /* Unsupported channels never fan out. */
            }
        }
    }

    void missingWhisper(Player from, String name, String message) {
        if (config.chat().logWhispers()) {
            var origin =
                    from.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse("proxy");
            audit.offer(
                    ChatChannel.WHISPER.entry(
                            from.getUniqueId(), origin, "status=offline name=" + name, message),
                    config.chat().logLimit());
        }
        from.sendMessage(text.get("chat.no_target"));
    }

    /** /귓 and /답장 enter the same policy and audit path as relayed whispers. */
    void whisper(Player from, UUID to, String message) {
        var origin = from.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse("proxy");
        deliver(
                new ChatMessage(
                        from.getUniqueId(),
                        from.getUsername(),
                        origin,
                        "whisper",
                        message,
                        java.util.List.of(to),
                        null,
                        false,
                        config.chat().logWhispers()));
    }

    private void sendWhisper(ChatMessage chat) {
        if (chat.recipients().size() != 1) return;
        UUID from = chat.sender();
        UUID to = chat.recipients().getFirst();
        Optional<Player> target = proxy.getPlayer(to);
        if (target.isEmpty()) {
            record(chat, ChatChannel.WHISPER, "status=offline to=" + to);
            proxy.getPlayer(from).ifPresent(p -> p.sendMessage(text.get("chat.no_target")));
            return;
        }
        Player recipient = target.get();
        if (!record(
                chat,
                ChatChannel.WHISPER,
                "status=accepted to=" + to + " name=" + recipient.getUsername())) return;
        String clean = filter(chat.message());
        recipient.sendMessage(
                text.get(
                        "chat.whisper_from",
                        Placeholder.unparsed("name", chat.senderName()),
                        Placeholder.unparsed("message", clean)));
        proxy.getPlayer(from)
                .ifPresent(
                        p ->
                                p.sendMessage(
                                        text.get(
                                                "chat.whisper_to",
                                                Placeholder.unparsed(
                                                        "name", recipient.getUsername()),
                                                Placeholder.unparsed("message", clean))));
        lastWhisper.put(to, from);
        lastWhisper.put(from, to);
    }

    Optional<UUID> lastPartner(UUID player) {
        return Optional.ofNullable(lastWhisper.get(player));
    }

    void forget(UUID player) {
        senders.remove(player);
        lastWhisper.remove(player);
    }

    /**
     * If the backend rendered a line (with PlaceholderAPI), only fills the message slot; otherwise
     * harbor-proxy.yml chat.format.
     */
    private Component format(ChatMessage chat, String message) {
        Component drawn = drawn(chat, message);
        if (drawn != null) {
            return drawn;
        }
        return text.get(
                "chat.format",
                Placeholder.unparsed("server", chat.server()),
                Placeholder.unparsed("name", chat.senderName()),
                Placeholder.unparsed("message", message));
    }

    /**
     * Briefly blocks repeated identical lines or several lines per second (proposed values in
     * harbor-proxy.yml).
     */
    private boolean allow(UUID sender, String message) {
        SenderState state = senders.computeIfAbsent(sender, k -> new SenderState());
        return allow(state, message, Instant.now(), config.chat());
    }

    static boolean allow(SenderState state, String message, Instant now, ProxyConfig.Chat limits) {
        synchronized (state) {
            if (now.isBefore(state.blockedUntil)) {
                return false;
            }
            if (state.recent.isEmpty()
                    || !now.isBefore(
                            state.recent.getLast().plusSeconds(Math.max(1, limits.blockSeconds()))))
                state.repeats = 0;
            state.repeats = message.equalsIgnoreCase(state.lastMessage) ? state.repeats + 1 : 1;
            state.lastMessage = message;
            state.recent.addLast(now);
            while (!state.recent.isEmpty()
                    && state.recent.peekFirst().isBefore(now.minusSeconds(1))) {
                state.recent.pollFirst();
            }
            if (state.repeats >= limits.repeatLimit()
                    || state.recent.size() > limits.linesPerSecond()) {
                state.blockedUntil = now.plusSeconds(limits.blockSeconds());
                state.repeats = 0;
                state.recent.clear();
                return false;
            }
            return true;
        }
    }

    private String filter(String message) {
        return words.mask(message);
    }

    private static @Nullable Component drawn(ChatMessage chat, String message) {
        String formatted = chat.formatted();
        if (formatted == null || formatted.isBlank()) {
            return null;
        }
        try {
            return GsonComponentSerializer.gson()
                    .deserialize(formatted)
                    .replaceText(
                            TextReplacementConfig.builder()
                                    .matchLiteral(ProxyMessages.MESSAGE_SLOT)
                                    .replacement(Component.text(message))
                                    .build());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
