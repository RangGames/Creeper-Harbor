package wiki.creeper.harbor.tools.wildlife;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Reads the small subset of Python literals the wildlife prototype tables use: strings, numbers,
 * None/True/False, lists, tuples, {@code {'k': v}} dicts and {@code dict(k=v)} calls. Lists and
 * tuples become {@link List}, dicts become insertion-ordered {@link Map}, numbers {@link Double},
 * None {@code null}. Anything else is an error with its offset.
 */
final class PythonLiteral {

    private final String src;
    private int pos;

    private PythonLiteral(String src, int pos) {
        this.src = src;
        this.pos = pos;
    }

    /**
     * The value assigned to a top-level name ({@code NAME = <literal>}) in a Python source file.
     *
     * @throws IllegalArgumentException if the name is missing or the literal cannot be read
     */
    static @Nullable Object assignment(String source, String name) {
        int at =
                findAssignment(source, name)
                        .orElseThrow(() -> new IllegalArgumentException(name + " = 를 찾지 못했습니다"));
        PythonLiteral p = new PythonLiteral(source, at);
        return p.value();
    }

    private static Optional<Integer> findAssignment(String source, String name) {
        int from = 0;
        while (true) {
            int i = source.indexOf(name, from);
            if (i < 0) {
                return Optional.empty();
            }
            boolean lineStart = i == 0 || source.charAt(i - 1) == '\n';
            int j = i + name.length();
            while (j < source.length() && source.charAt(j) == ' ') {
                j++;
            }
            if (lineStart && j < source.length() && source.charAt(j) == '=') {
                return Optional.of(j + 1);
            }
            from = i + name.length();
        }
    }

    private @Nullable Object value() {
        skip();
        char c = peek();
        if (c == '{') {
            return dict();
        }
        if (c == '[') {
            return sequence('[', ']');
        }
        if (c == '(') {
            return sequence('(', ')');
        }
        if (c == '\'' || c == '"') {
            return string();
        }
        if (c == '-' || c == '+' || c == '.' || Character.isDigit(c)) {
            return number();
        }
        if (Character.isLetter(c) || c == '_') {
            String word = identifier();
            return switch (word) {
                case "None" -> null;
                case "True" -> true;
                case "False" -> false;
                case "dict" -> dictCall();
                default -> throw error("알 수 없는 이름 " + word);
            };
        }
        throw error("읽을 수 없는 값");
    }

    private Map<String, @Nullable Object> dict() {
        expect('{');
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        while (true) {
            skip();
            if (peek() == '}') {
                pos++;
                return out;
            }
            Object key = value();
            if (!(key instanceof String k)) {
                throw error("dict 키는 문자열이어야 합니다");
            }
            skip();
            expect(':');
            out.put(k, value());
            if (!comma('}')) {
                return out;
            }
        }
    }

    private Map<String, @Nullable Object> dictCall() {
        skip();
        expect('(');
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        while (true) {
            skip();
            if (peek() == ')') {
                pos++;
                return out;
            }
            String key = identifier();
            skip();
            expect('=');
            out.put(key, value());
            if (!comma(')')) {
                return out;
            }
        }
    }

    private List<@Nullable Object> sequence(char open, char close) {
        expect(open);
        List<@Nullable Object> out = new ArrayList<>();
        while (true) {
            skip();
            if (peek() == close) {
                pos++;
                return out;
            }
            out.add(value());
            if (!comma(close)) {
                return out;
            }
        }
    }

    /** After an item: true if another may follow, false if the closing bracket was read. */
    private boolean comma(char close) {
        skip();
        char c = peek();
        if (c == ',') {
            pos++;
            return true;
        }
        if (c == close) {
            pos++;
            return false;
        }
        throw error("',' 또는 '" + close + "'가 와야 합니다");
    }

    private String string() {
        char quote = src.charAt(pos++);
        StringBuilder b = new StringBuilder();
        while (pos < src.length()) {
            char c = src.charAt(pos++);
            if (c == quote) {
                return b.toString();
            }
            if (c == '\\' && pos < src.length()) {
                c = src.charAt(pos++);
            }
            b.append(c);
        }
        throw error("문자열이 끝나지 않았습니다");
    }

    private Double number() {
        int start = pos;
        if (peek() == '-' || peek() == '+') {
            pos++;
        }
        while (pos < src.length()
                && (Character.isDigit(src.charAt(pos))
                        || src.charAt(pos) == '.'
                        || src.charAt(pos) == 'e'
                        || src.charAt(pos) == 'E')) {
            pos++;
        }
        try {
            return Double.parseDouble(src.substring(start, pos));
        } catch (NumberFormatException e) {
            throw error("숫자가 아닙니다: " + src.substring(start, pos));
        }
    }

    private String identifier() {
        int start = pos;
        while (pos < src.length()
                && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
            pos++;
        }
        if (start == pos) {
            throw error("이름이 와야 합니다");
        }
        return src.substring(start, pos);
    }

    /** Skips spaces, newlines and {@code #} comments. */
    private void skip() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == '#') {
                while (pos < src.length() && src.charAt(pos) != '\n') {
                    pos++;
                }
            } else if (Character.isWhitespace(c)) {
                pos++;
            } else {
                return;
            }
        }
    }

    private char peek() {
        if (pos >= src.length()) {
            throw error("파일이 끝났습니다");
        }
        return src.charAt(pos);
    }

    private void expect(char c) {
        if (peek() != c) {
            throw error("'" + c + "'가 와야 합니다");
        }
        pos++;
    }

    private IllegalArgumentException error(String message) {
        int line = 1;
        for (int i = 0; i < Math.min(pos, src.length()); i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        return new IllegalArgumentException(message + " (" + line + "행)");
    }
}
