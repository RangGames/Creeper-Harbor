package wiki.creeper.harbor.season.hof;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.season.ranking.BossMembers;

/** Filter legacy records at display time without changing historical data. */
public final class RecordLabels {
    private RecordLabels() {}

    public static String player(MessageService messages, @Nullable UUID id, @Nullable String name) {
        if (name == null
                || name.isBlank()
                || name.equals("?")
                || (id != null
                        && (id.toString().equalsIgnoreCase(name)
                                || id.toString().substring(0, 8).equalsIgnoreCase(name)))) {
            return messages.plainText("display_fallback.player");
        }
        return name;
    }

    public static String detail(String key, String value) {
        if (!key.equals("level") && !key.equals("species") && !key.equals("members")) return "";
        if (value.matches("[0-9]{1,6}")) return value;
        if (!key.equals("members")) return "";
        int count = BossMembers.parse(value).size();
        return count > 0 ? Integer.toString(count) : "";
    }
}
