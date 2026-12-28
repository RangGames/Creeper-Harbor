package wiki.creeper.harbor.core.api;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

/**
 * Builds text from messages_ko.yml keys (MiniMessage). Code never contains text directly. It only
 * reads the snapshot, so any thread may use it.
 */
public interface MessageService {

    /** Missing translations are logged once and never shown as keys. */
    Component get(String key, TagResolver... resolvers);

    void send(Audience audience, String key, TagResolver... resolvers);

    /** Localized label for string-only UI fields. */
    default String plainText(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(get(key));
    }

    boolean has(String key);
}
