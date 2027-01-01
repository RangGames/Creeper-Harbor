package wiki.creeper.harbor.core.api.mail;

import java.util.ArrayList;
import java.util.List;

final class LetterText {
    private LetterText() {}

    static String normalize(String input) {
        return input.replace("\r\n", "\n").replace('\r', '\n').replace("<br>", "\n").strip();
    }

    static boolean valid(String body) {
        return !body.isBlank()
                && body.codePointCount(0, body.length()) <= 500
                && body.chars().filter(c -> c == '\n').count() <= 40;
    }

    static String preview(String body) {
        String line = normalize(body).replace('\n', ' ');
        return line.codePointCount(0, line.length()) > 20
                ? line.substring(0, line.offsetByCodePoints(0, 20)) + "…"
                : line;
    }

    // Leave space for the header and clickable footer, including wide CJK glyphs.
    static List<String> pages(String body) {
        List<String> lines = new ArrayList<>();
        for (String line : normalize(body).split("\n", -1)) {
            while (line.codePointCount(0, line.length()) > 10) {
                int end = line.offsetByCodePoints(0, 10);
                lines.add(line.substring(0, end));
                line = line.substring(end);
            }
            lines.add(line);
        }
        List<String> pages = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += 7) {
            pages.add(String.join("\n", lines.subList(i, Math.min(lines.size(), i + 7))));
        }
        return pages;
    }
}
