package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.TaleBranch;

/** Keeps printed stage directions out of the NPC's spoken lines. */
public final class QuestLines {
    // Proposed maximum for a single in-world speech page.
    private static final int PAGE_LIMIT = 46;
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"|“([^”]+)”");

    private QuestLines() {}

    public static boolean tale(QuestDef def) {
        return def.id().id().path().startsWith(TaleBranch.PREFIX);
    }

    public static Component aside(Component line) {
        return Component.text("(", NamedTextColor.GRAY).append(line).append(Component.text(")"));
    }

    static String voiceKey(QuestDef def) {
        return "quest_voice." + def.id().id().path().replace('/', '.');
    }

    static String quoted(String line) {
        return "“" + line + "”";
    }

    /** Older chapters mix quoted speech, letter extracts and narration in one paragraph. */
    static String printed(String text) {
        var matcher = QUOTED.matcher(text);
        List<String> pieces = new ArrayList<>();
        int from = 0;
        while (matcher.find()) {
            String before = text.substring(from, matcher.start()).strip();
            if (!before.isEmpty()) pieces.add("(" + before + ")");
            pieces.add(quoted(text.substring(matcher.start() + 1, matcher.end() - 1)));
            from = matcher.end();
        }
        String tail = text.substring(from).strip();
        if (!tail.isEmpty()) pieces.add("(" + tail + ")");
        return String.join(" ", pieces);
    }

    // Printed lines are wrapped for item lore. In-world pages use complete sentences instead.
    static List<String> wrap(String text) {
        List<String> result = new ArrayList<>();
        int start = 0;
        while (text.length() - start > 26) {
            int end = text.lastIndexOf(' ', start + 26);
            if (end <= start) break;
            result.add(text.substring(start, end));
            start = end + 1;
        }
        if (start < text.length()) result.add(text.substring(start));
        return result;
    }

    static List<Component> pages(Component line) {
        var text = QuestEngine.plain(line);
        if (text.length() <= PAGE_LIMIT) return List.of(line);
        List<Component> result = new ArrayList<>();
        for (String page : pages(text)) result.add(ClickHints.decorate(Component.text(page)));
        return result;
    }

    static List<String> pages(String text) {
        List<String> result = new ArrayList<>();
        // Prefer pauses over word breaks.
        String rest = text.strip();
        while (rest.length() > PAGE_LIMIT) {
            int cut = rest.lastIndexOf(' ', PAGE_LIMIT);
            if (cut < 1) break;
            for (int i = cut; i >= 12; i--) {
                if (rest.charAt(i) == ' ' && ".?!…".indexOf(rest.charAt(i - 1)) >= 0) {
                    cut = i;
                    break;
                }
            }
            result.add(rest.substring(0, cut));
            rest = rest.substring(cut + 1).stripLeading();
        }
        if (!rest.isEmpty()) result.add(rest);
        return List.copyOf(result);
    }

    static List<String> taleSpeech(List<String> description, String previous) {
        List<String> lines = new ArrayList<>(pages(previous));
        if (description.size() > 1)
            lines.addAll(pages(String.join(" ", description.subList(1, description.size()))));
        return List.copyOf(lines);
    }
}
