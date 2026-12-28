package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.MiniMessage;
import wiki.creeper.harbor.common.id.HarborId;

/** Only the trusted content name is MiniMessage. User input remains plain text. */
public final class EntryNames {
    private EntryNames() {}

    public static String plain(String name) {
        return MiniMessage.miniMessage().stripTags(name);
    }

    private static String compact(String text) {
        return text.replace(" ", "")
                .replace("'", "")
                .replace("‘", "")
                .replace("’", "")
                .toLowerCase(Locale.ROOT);
    }

    private static boolean catfish(HarborId id) {
        return id.path().equals("boss/swamp_catfish");
    }

    public static void suggest(
            SuggestionsBuilder builder, HarborId id, String displayName, boolean records) {
        String label = plain(displayName);
        String input = builder.getRemainingLowerCase().stripLeading();
        String part = compact(input);
        if (part.isEmpty()
                || compact(label).contains(part)
                || id.name().startsWith(input)
                || id.path().startsWith(input)
                || id.toString().startsWith(input)
                || (catfish(id) && "그놈".startsWith(part))) {
            builder.suggest(label);
        }
        if (records) {
            int split = input.lastIndexOf(' ');
            if (split > 0
                    && "전체".startsWith(input.substring(split + 1))
                    && matches(input.substring(0, split), id, displayName)) {
                builder.suggest(label + " 전체");
            }
        }
    }

    static String recordName(String input) {
        String text = input.strip();
        return text.endsWith(" 전체") ? text.substring(0, text.length() - 3).stripTrailing() : text;
    }

    public static boolean matches(String input, HarborId id, String displayName) {
        String key = input.strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return false;
        if (key.equals(id.name()) || key.equals(id.path()) || key.equals(id.toString()))
            return true;
        String text = compact(key);
        return !text.isEmpty()
                && (text.equals(compact(plain(displayName))) || (catfish(id) && text.equals("그놈")));
    }
}
