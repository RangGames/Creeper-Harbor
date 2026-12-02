package wiki.creeper.harbor.common.chat;

import com.google.gson.reflect.TypeToken;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.util.Json;

/**
 * Banned-word filter shared by the proxy chat and backend name checks (proposed). The word list is
 * owned by the proxy ({@code harbor-proxy.yml chat.banned_words}): the proxy masks chat with {@link
 * #mask} and publishes the list to the Redis key {@value #REDIS_KEY} at startup, and backends read
 * it with {@link #load} to reject names (pet names, display names) that {@link #matches} it.
 * Immutable, so any thread may use it.
 */
public final class WordFilter {

    /** Redis string key: JSON array of the proxy's banned words. */
    public static final String REDIS_KEY = "harbor:chat:banned_words";

    public static final WordFilter EMPTY = new WordFilter(List.of());

    private final List<String> words;
    private final List<String> lowered;

    private WordFilter(List<String> words) {
        this.words = words;
        this.lowered = words.stream().map(w -> w.toLowerCase(Locale.ROOT)).toList();
    }

    public static WordFilter of(Collection<String> words) {
        return words.isEmpty() ? EMPTY : new WordFilter(List.copyOf(words));
    }

    public List<String> words() {
        return words;
    }

    /**
     * Chat masking: each banned word (case-insensitive) is replaced with as many {@code *}. This is
     * the proxy chat behaviour.
     */
    public String mask(String message) {
        String result = message;
        for (String word : words) {
            if (!word.isEmpty()
                    && result.toLowerCase(Locale.ROOT).contains(word.toLowerCase(Locale.ROOT))) {
                result = result.replaceAll("(?i)" + Pattern.quote(word), "*".repeat(word.length()));
            }
        }
        return result;
    }

    /**
     * Whether a name contains a banned word (case-insensitive). Stricter than chat: the name is
     * also checked with spaces, punctuation and symbols removed, so {@code "a.b c"} matches the
     * word {@code "abc"} (proposed).
     */
    public boolean matches(String text) {
        if (lowered.isEmpty()) {
            return false;
        }
        String plain = text.toLowerCase(Locale.ROOT);
        String compact = compact(plain);
        for (String word : lowered) {
            if (word.isEmpty()) {
                continue;
            }
            if (plain.contains(word)) {
                return true;
            }
            String w = compact(word);
            if (!w.isEmpty() && compact.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** Letters and digits only. */
    static String compact(String text) {
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }

    // ------------------------------------------------------------------ Redis (I/O)

    /** Publishes the word list (proxy, at startup). I/O. */
    public static void publish(Redis redis, Collection<String> words) {
        redis.sync().set(REDIS_KEY, Json.GSON.toJson(List.copyOf(words)));
    }

    /** Reads the published list; empty filter if there is none. I/O, throws on Redis errors. */
    public static WordFilter load(Redis redis) {
        return parse(redis.sync().get(REDIS_KEY));
    }

    static WordFilter parse(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return EMPTY;
        }
        List<String> list = Json.GSON.fromJson(json, new TypeToken<List<String>>() {}.getType());
        return list == null
                ? EMPTY
                : of(list.stream().filter(w -> w != null && !w.isBlank()).toList());
    }
}
