package wiki.creeper.harbor.core.api;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * Last-resort labels for saved references absent from the current backend. Never use for unlocks.
 */
public final class ContentNames {
    private static final Map<HarborId, String> NAMES = load();
    private static final Set<HarborId> WARNED = ConcurrentHashMap.newKeySet();

    private ContentNames() {}

    private static Map<HarborId, String> load() {
        var names = new HashMap<HarborId, String>();
        try (var reader =
                new BufferedReader(
                        new InputStreamReader(
                                Objects.requireNonNull(
                                        ContentNames.class.getResourceAsStream(
                                                "/harbor-labels.tsv")),
                                StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                int split = line.indexOf('\t');
                names.put(HarborId.parse(line.substring(0, split)), line.substring(split + 1));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(names);
    }

    public static String plain(HarborId id) {
        String name = NAMES.get(id);
        if (name != null) return MiniMessage.miniMessage().stripTags(name);
        if (WARNED.add(id))
            LoggerFactory.getLogger(ContentNames.class).warn("Missing content name: {}", id);
        return "…";
    }

    public static Component component(HarborId id) {
        return Component.text(plain(id));
    }
}
