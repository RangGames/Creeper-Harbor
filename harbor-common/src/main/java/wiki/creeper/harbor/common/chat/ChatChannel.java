package wiki.creeper.harbor.common.chat;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import wiki.creeper.harbor.common.db.PlayerLogBuffer.Entry;

/** Stable player_log actions shared by the proxy, Core and chat-producing modules. */
public enum ChatChannel {
    GLOBAL,
    SERVER,
    PARTY,
    FLEET,
    WHISPER,
    DM,
    GROUP,
    OPEN,
    BOTTLE,
    MAHJONG,
    TEAM,
    EMOTE;

    public String action() {
        return "chat." + name().toLowerCase(Locale.ROOT);
    }

    /** Metadata comes from the server. Treat everything after the first text= as user input. */
    public static String detail(String context, String message) {
        String value = (context.isEmpty() ? "" : context + " ") + "text=" + message;
        value = value.replace('\r', ' ').replace('\n', ' ');
        if (value.length() <= 1024) return value;
        int end = Character.isHighSurrogate(value.charAt(1022)) ? 1022 : 1023;
        return value.substring(0, end) + "…";
    }

    public Entry entry(UUID sender, String server, String context, String message) {
        return new Entry(
                UUID.randomUUID(),
                sender,
                "chat",
                action(),
                detail(context, message),
                null,
                null,
                null,
                null,
                Instant.now(),
                server);
    }
}
