package wiki.creeper.harbor.quest.editor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import wiki.creeper.harbor.common.yaml.EntryYaml;

/**
 * YAML read/write for the quest editor: Common {@link EntryYaml} with the quest key order. Instead
 * of rewriting the whole file it replaces only that quest's entry block, preserving other entries'
 * comments and formatting.
 */
public final class QuestYaml {

    /** Key order to write (the remaining keys follow in their original order). */
    static final List<String> ORDER =
            List.of(
                    "id",
                    "name",
                    "type",
                    "chapter",
                    "description",
                    "requires",
                    "pool",
                    "start_npc",
                    "end_npc",
                    "offer_style",
                    "cutscene",
                    "cutscene_at",
                    "objectives_mode",
                    "objectives",
                    "rewards",
                    "repeat",
                    "donate_delivered",
                    "abandonable",
                    "time_window");

    private QuestYaml() {}

    /** The entry with that ID from the file text as plain Java values. */
    public static Optional<Map<String, Object>> read(String fileText, String id) {
        return EntryYaml.read(fileText, id);
    }

    /** Replaces that entry block (appends it if absent). */
    public static String replace(String fileText, String id, String entryText) {
        return EntryYaml.replace(fileText, id, entryText);
    }

    /** Removes the entry block. Unchanged if absent. */
    public static String remove(String fileText, String id) {
        return EntryYaml.remove(fileText, id);
    }

    public static boolean contains(String fileText, String id) {
        return EntryYaml.contains(fileText, id);
    }

    /** One quest entry as text, keys in {@link #ORDER}. */
    public static String emit(Map<String, Object> entry) {
        return EntryYaml.emit(entry, ORDER);
    }

    static String scalar(Object value, boolean inFlow) {
        return EntryYaml.scalar(value, inFlow);
    }
}
