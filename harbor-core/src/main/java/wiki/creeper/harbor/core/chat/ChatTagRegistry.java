package wiki.creeper.harbor.core.chat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.ChatTags;

/**
 * Module-provided chat format tags (ChatTags implementation, proposed). {@link #resolver} renders
 * every registered tag for one sender; the built-in names stay empty when nobody provides them.
 */
public final class ChatTagRegistry implements ChatTags {

    private record Entry(Plugin owner, String name, Function<Player, Component> provider) {}

    private final List<Entry> entries = new CopyOnWriteArrayList<>();
    private final Logger log;

    private final ChatHeads heads;

    @Override
    public Component head(Player player) {
        return heads.head(player);
    }

    public ChatTagRegistry(Logger log, ChatHeads heads) {
        this.heads = heads;
        this.log = log;
    }

    @Override
    public void register(Plugin owner, String name, Function<Player, Component> provider) {
        if (!name.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("chat tag name must be [a-z0-9_]+: " + name);
        }
        entries.removeIf(e -> e.name().equals(name));
        entries.add(new Entry(owner, name, provider));
    }

    /** Tag values for this sender (main thread). */
    public TagResolver resolver(Player player) {
        entries.removeIf(e -> !e.owner().isEnabled());
        Map<String, Component> values = new LinkedHashMap<>();
        values.put(TITLE, Component.empty());
        values.put(CHAT_ICON, Component.empty());
        for (Entry e : entries) {
            try {
                values.put(e.name(), e.provider().apply(player));
            } catch (RuntimeException ex) {
                log.warn("채팅 태그 <{}> 오류 ({})", e.name(), e.owner().getName(), ex);
            }
        }
        TagResolver.Builder builder = TagResolver.builder();
        values.forEach((k, v) -> builder.resolver(Placeholder.component(k, v)));
        return builder.build();
    }
}
