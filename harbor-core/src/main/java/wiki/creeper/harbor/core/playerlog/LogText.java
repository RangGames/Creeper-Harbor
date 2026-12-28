package wiki.creeper.harbor.core.playerlog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Text helpers for player_log rows (no server API, unit tested). */
final class LogText {

    private static final java.util.regex.Pattern WORDS = java.util.regex.Pattern.compile("[\\s,]+");

    private LogText() {}

    static String clip(String value, int max) {
        if (value.length() <= max) return value;
        if (max <= 0) return "";
        int end = max - 1;
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end) + "…";
    }

    /** Escapes LIKE wildcards with '!' (the query uses ESCAPE '!'). */
    static String likeEscape(String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /** Command label without slash, namespace or case ({@code /Minecraft:TP a} → {@code tp}). */
    static String label(String commandLine) {
        String line = commandLine.stripLeading();
        if (line.startsWith("/")) line = line.substring(1).stripLeading();
        int space = separator(line);
        String label = space < 0 ? line : line.substring(0, space);
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        return label.toLowerCase(Locale.ROOT);
    }

    /** Hides the arguments of sensitive commands (passwords): {@code /login ***}. */
    static String maskCommand(String commandLine, Set<String> masked) {
        String label = label(commandLine);
        if (!masked.contains(label)) {
            return commandLine;
        }
        String line = commandLine.stripLeading();
        if (line.startsWith("/")) line = line.substring(1).stripLeading();
        int space = separator(line);
        if (space >= 0) space += commandLine.length() - line.length();
        return space < 0 ? commandLine : commandLine.substring(0, space) + " ***";
    }

    private static int separator(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (Character.isWhitespace(line.charAt(i))) return i;
        }
        return -1;
    }

    /** Space- or comma-separated words from balance.yml, lowercased. */
    static Set<String> words(@Nullable Object value) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        if (value instanceof Collection<?> list) {
            for (Object o : list) {
                out.addAll(words(o));
            }
        } else if (value != null) {
            for (String w : WORDS.split(String.valueOf(value), -1)) {
                String t = w.strip().toLowerCase(Locale.ROOT);
                if (t.startsWith("/")) {
                    t = t.substring(1);
                }
                if (!t.isEmpty()) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    /**
     * Item count change between two snapshots: {@code +3 cod, -1 harbor:item/rod}. Keys sorted, at
     * most {@code maxItems} shown, the rest summarized as {@code …+n}. Empty if nothing changed.
     */
    static String diff(Map<String, Integer> before, Map<String, Integer> after, int maxItems) {
        TreeMap<String, Integer> delta = new TreeMap<>();
        after.forEach((k, v) -> delta.merge(k, v, Integer::sum));
        before.forEach((k, v) -> delta.merge(k, -v, Integer::sum));
        List<String> parts = new ArrayList<>();
        int hidden = 0;
        for (var e : delta.entrySet()) {
            int d = e.getValue();
            if (d == 0) {
                continue;
            }
            if (parts.size() >= maxItems) {
                hidden++;
                continue;
            }
            parts.add((d > 0 ? "+" : "") + d + " " + e.getKey());
        }
        if (hidden > 0) {
            parts.add("…+" + hidden);
        }
        return String.join(", ", parts);
    }

    /**
     * Event data as {@code key=value} pairs for the detail column. Skips the keys that only repeat
     * the row's own player, sorts keys so rows read the same way every time.
     */
    static String eventDetail(Map<String, ?> data, @Nullable UUID self) {
        String selfText = self == null ? null : self.toString();
        StringBuilder sb = new StringBuilder();
        new TreeMap<>(data)
                .forEach(
                        (k, v) -> {
                            if (v == null || (selfText != null && selfText.equals(v.toString()))) {
                                return;
                            }
                            if (!sb.isEmpty()) {
                                sb.append(' ');
                            }
                            sb.append(k).append('=').append(v);
                        });
        return sb.toString();
    }

    /** Duration as {@code 1h 05m} / {@code 12m 03s}. */
    static String duration(long seconds) {
        long s = Math.max(0, seconds);
        if (s >= 3600) {
            return String.format(Locale.ROOT, "%dh %02dm", s / 3600, (s % 3600) / 60);
        }
        return String.format(Locale.ROOT, "%dm %02ds", s / 60, s % 60);
    }
}
