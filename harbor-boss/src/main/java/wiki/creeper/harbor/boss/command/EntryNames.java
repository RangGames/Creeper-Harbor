package wiki.creeper.harbor.boss.command;

import java.util.Locale;
import net.kyori.adventure.text.minimessage.MiniMessage;
import wiki.creeper.harbor.common.id.HarborId;

/** Only the trusted content name is MiniMessage. User input remains plain text. */
public final class EntryNames {
    private EntryNames() {}

    public static String plain(String name) {
        return MiniMessage.miniMessage().stripTags(name);
    }

    public static boolean matches(String input, HarborId id, String displayName) {
        String key = input.strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return false;
        if (key.equals(id.name()) || key.equals(id.path()) || key.equals(id.toString()))
            return true;
        return key.replace(" ", "").equalsIgnoreCase(plain(displayName).replace(" ", ""));
    }
}
