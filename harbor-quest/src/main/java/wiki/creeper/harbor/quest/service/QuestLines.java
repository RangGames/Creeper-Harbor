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
    // Maximum for a single in-world speech page.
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

    // Plain-text callers use a narrow line. The book itself wraps styled paragraphs in pixels.
    static List<String> wrap(String text) {
        return split(text, 26, false);
    }

    static List<Component> pages(Component line) {
        var text = QuestEngine.plain(line);
        if (text.length() <= PAGE_LIMIT && !text.contains("\n")) return List.of(line);
        List<Component> result = new ArrayList<>();
        for (String page : pages(text)) result.add(ClickHints.decorate(Component.text(page)));
        return result;
    }

    static List<String> pages(String text) {
        return split(text, PAGE_LIMIT, true);
    }

    private static List<String> split(String text, int limit, boolean sentence) {
        List<String> result = new ArrayList<>();
        for (String paragraph : text.lines().toList()) {
            String rest = paragraph.strip();
            while (rest.codePointCount(0, rest.length()) > limit) {
                int end = rest.offsetByCodePoints(0, limit);
                int cut = rest.lastIndexOf(' ', end);
                if (sentence) {
                    // Keep a polite ending with its clause instead of leaving one word on a page.
                    if (cut > 0 && rest.codePointCount(cut, rest.length()) <= 12) {
                        int earlier =
                                rest.lastIndexOf(' ', rest.offsetByCodePoints(rest.length(), -13));
                        if (earlier >= 12) cut = earlier;
                    }
                    for (int i = cut; i >= 12; i--) {
                        if (rest.charAt(i) == ' ' && ".?!…".indexOf(rest.charAt(i - 1)) >= 0) {
                            cut = i;
                            break;
                        }
                    }
                }
                // Keep the first glyph of the next page even when there is no separator.
                if (cut <= 0) cut = end;
                result.add(rest.substring(0, cut).stripTrailing());
                rest = rest.substring(cut).stripLeading();
            }
            if (!rest.isEmpty()) result.add(rest);
        }
        return List.copyOf(result);
    }

    static List<String> taleSpeech(List<String> description, String previous) {
        List<String> lines = new ArrayList<>(pages(previous));
        if (description.size() > 1)
            lines.addAll(pages(String.join(" ", description.subList(1, description.size()))));
        return List.copyOf(lines);
    }
}
