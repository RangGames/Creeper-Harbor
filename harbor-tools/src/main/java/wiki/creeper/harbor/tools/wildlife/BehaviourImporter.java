package wiki.creeper.harbor.tools.wildlife;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Converts the wildlife prototype tables ({@code GROUPS} and {@code BEHAVE} in the datapack
 * prototype {@code build_pack.py}) into {@code content/wildlife/behaviours.yml}.
 *
 * <p>The YAML is edited line by line so its comments and layout stay; every entry is a one-line
 * flow map. Mapping:
 *
 * <ul>
 *   <li>GROUPS {@code sp, idle, idle_steps, base} → {@code special_pct, idle_pct, idle_sec,
 *       speed_base} ({@code idle_steps} are 10 Hz animation steps, so seconds = steps / 10).
 *   <li>BEHAVE {@code (group, speed, reps, motion, particle)} → {@code group, speed_delta, reps,
 *       impulse, particle} (no impulse / particle when the prototype has None).
 * </ul>
 *
 * The prototype's motion is a vanilla Motion (blocks/tick, then vanilla drag) while {@code impulse}
 * is blocks/second with the simulator's own decay, so the numbers are copied as they are (as the
 * hand-made file did) times {@code impulseScale}.
 *
 * <p>Fields only the YAML has ({@code threat_radius}, {@code bait_chance}, {@code threat}, {@code
 * teleport}) are never touched. Merge mode (default) keeps every existing value (the file holds
 * values from design doc '17-3' 9.3 on purpose), adds the groups and actions the file lacks and
 * reports the differences. Replace mode overwrites the prototype's own fields too, except on lines
 * whose comment contains {@value #KEEP_MARK} (values set from the design documents).
 */
public final class BehaviourImporter {

    /** Line comment that protects an entry from replace mode. */
    static final String KEEP_MARK = "문서 값";

    /** Fields the prototype owns. */
    private static final Set<String> GROUP_KEYS =
            Set.of("special_pct", "idle_pct", "idle_sec", "speed_base");

    private static final Set<String> ACTION_KEYS =
            Set.of("group", "speed_delta", "reps", "impulse", "particle");

    /** Whole-number fields written without a decimal point. */
    private static final Set<String> INTEGERS = Set.of("special_pct", "idle_pct", "reps");

    private static final Pattern SECTION = Pattern.compile("^([a-z_]+):\\s*$");
    private static final Pattern ENTRY =
            Pattern.compile("^(  ([a-z0-9_]+):\\s*)\\{(.*)\\}(\\s*#.*)?$");

    /** What changed. */
    public record Report(
            List<String> added,
            List<String> replaced,
            List<String> differences,
            List<String> extra) {}

    private BehaviourImporter() {}

    /**
     * @param prototype build_pack.py
     * @param yaml content/wildlife/behaviours.yml (rewritten in place)
     * @param replace overwrite the prototype's fields instead of only adding missing entries
     * @param impulseScale multiplier from prototype Motion to impulse
     */
    public static Report run(Path prototype, Path yaml, boolean replace, double impulseScale)
            throws IOException {
        String source = Files.readString(prototype, StandardCharsets.UTF_8);
        Map<String, Map<String, Object>> groups = groups(source);
        Map<String, Map<String, Object>> actions = actions(source, impulseScale);
        List<String> lines =
                new ArrayList<>(
                        List.of(
                                Files.readString(yaml, StandardCharsets.UTF_8)
                                        .replace("\r\n", "\n")
                                        .split("\n", -1)));
        Report report =
                new Report(
                        new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        apply(lines, "groups", groups, GROUP_KEYS, replace, report);
        apply(lines, "actions", actions, ACTION_KEYS, replace, report);
        Files.writeString(yaml, String.join("\n", lines), StandardCharsets.UTF_8);
        return report;
    }

    // ------------------------------------------------------------------ prototype

    static Map<String, Map<String, Object>> groups(String source) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Map.Entry<String, @Nullable Object> e : map(source, "GROUPS").entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> g)) {
                throw new IllegalArgumentException("GROUPS." + e.getKey() + "가 dict가 아닙니다");
            }
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("special_pct", num(g.get("sp"), "GROUPS." + e.getKey() + ".sp"));
            f.put("idle_pct", num(g.get("idle"), "GROUPS." + e.getKey() + ".idle"));
            f.put(
                    "idle_sec",
                    num(g.get("idle_steps"), "GROUPS." + e.getKey() + ".idle_steps") / 10.0);
            f.put("speed_base", num(g.get("base"), "GROUPS." + e.getKey() + ".base"));
            out.put(e.getKey(), f);
        }
        return out;
    }

    static Map<String, Map<String, Object>> actions(String source, double impulseScale) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Map.Entry<String, @Nullable Object> e : map(source, "BEHAVE").entrySet()) {
            String where = "BEHAVE." + e.getKey();
            if (!(e.getValue() instanceof List<?> t) || t.size() != 5) {
                throw new IllegalArgumentException(where + "는 값 5개짜리 튜플이어야 합니다");
            }
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("group", str(t.get(0), where + "[0]"));
            f.put("speed_delta", num(t.get(1), where + "[1]"));
            f.put("reps", num(t.get(2), where + "[2]"));
            if (t.get(3) instanceof List<?> m) {
                List<Double> impulse = new ArrayList<>();
                for (Object v : m) {
                    impulse.add(num(v, where + "[3]") * impulseScale);
                }
                f.put("impulse", impulse);
            }
            if (t.get(4) != null) {
                f.put("particle", str(t.get(4), where + "[4]"));
            }
            out.put(e.getKey(), f);
        }
        return out;
    }

    private static Map<String, @Nullable Object> map(String source, String name) {
        Object v = PythonLiteral.assignment(source, name);
        if (!(v instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException(name + "가 dict가 아닙니다");
        }
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        m.forEach((k, val) -> out.put(String.valueOf(k), val));
        return out;
    }

    private static double num(@Nullable Object v, String where) {
        if (v instanceof Double d) {
            return d;
        }
        throw new IllegalArgumentException(where + "가 숫자가 아닙니다");
    }

    private static String str(@Nullable Object v, String where) {
        if (v instanceof String s) {
            return s;
        }
        throw new IllegalArgumentException(where + "가 문자열이 아닙니다");
    }

    // ------------------------------------------------------------------ YAML

    private static void apply(
            List<String> lines,
            String section,
            Map<String, Map<String, Object>> proto,
            Set<String> owned,
            boolean replace,
            Report report) {
        int start = -1;
        int end = lines.size();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = SECTION.matcher(lines.get(i));
            if (m.matches()) {
                if (start >= 0) {
                    end = i;
                    break;
                }
                if (m.group(1).equals(section)) {
                    start = i;
                }
            }
        }
        if (start < 0) {
            throw new IllegalArgumentException("behaviours.yml에 " + section + ": 절이 없습니다");
        }
        Map<String, Boolean> seen = new LinkedHashMap<>();
        int lastEntry = start;
        for (int i = start + 1; i < end; i++) {
            Matcher m = ENTRY.matcher(lines.get(i));
            if (!m.matches()) {
                continue;
            }
            lastEntry = i;
            String name = m.group(2);
            Map<String, Object> have = FlowMap.parse(m.group(3));
            Map<String, Object> want = proto.get(name);
            seen.put(name, Boolean.TRUE);
            if (want == null) {
                report.extra().add(section + "." + name);
                continue;
            }
            Map<String, Object> next = new LinkedHashMap<>(have);
            for (String key : owned) {
                Object a = have.get(key);
                Object b = want.get(key);
                if (!same(a, b)) {
                    report.differences()
                            .add(
                                    section
                                            + "."
                                            + name
                                            + "."
                                            + key
                                            + ": 파일 "
                                            + show(key, a)
                                            + " / 시제품 "
                                            + show(key, b));
                    if (b == null) {
                        next.remove(key);
                    } else {
                        next.put(key, b);
                    }
                }
            }
            String comment = m.group(4) == null ? "" : m.group(4);
            if (replace && !next.equals(have) && !comment.contains(KEEP_MARK)) {
                // Keep the prototype's field order first, then the YAML-only fields
                Map<String, Object> ordered = new LinkedHashMap<>();
                for (String key : want.keySet()) {
                    ordered.put(key, Objects.requireNonNull(next.get(key)));
                }
                next.forEach(ordered::putIfAbsent);
                lines.set(i, m.group(1) + FlowMap.format(ordered, INTEGERS) + comment);
                report.replaced().add(section + "." + name);
            }
        }
        List<String> add = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> e : proto.entrySet()) {
            if (!seen.containsKey(e.getKey())) {
                add.add("  " + e.getKey() + ": " + FlowMap.format(e.getValue(), INTEGERS));
                report.added().add(section + "." + e.getKey());
            }
        }
        if (!add.isEmpty()) {
            add.addFirst("  # 시제품 build_pack.py에서 가져옴 (behaviourImport)");
            lines.addAll(lastEntry + 1, add);
        }
    }

    private static boolean same(@Nullable Object a, @Nullable Object b) {
        if (a instanceof Double x && b instanceof Double y) {
            return Math.abs(x - y) < 1e-9;
        }
        if (a instanceof List<?> x && b instanceof List<?> y && x.size() == y.size()) {
            for (int i = 0; i < x.size(); i++) {
                if (!same(x.get(i), y.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return Objects.equals(a, b);
    }

    private static String show(String key, @Nullable Object v) {
        return v == null ? "(없음)" : FlowMap.value(key, v, INTEGERS);
    }

    /** One-line YAML flow maps ({@code {k: v, k: [a, b]}}) as the behaviour file writes them. */
    static final class FlowMap {

        private FlowMap() {}

        static Map<String, Object> parse(String body) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (String part : split(body)) {
                int colon = part.indexOf(':');
                if (colon < 0) {
                    throw new IllegalArgumentException("읽을 수 없는 항목: " + part);
                }
                out.put(part.substring(0, colon).trim(), scalar(part.substring(colon + 1).trim()));
            }
            return out;
        }

        private static List<String> split(String body) {
            List<String> out = new ArrayList<>();
            int depth = 0;
            int from = 0;
            for (int i = 0; i < body.length(); i++) {
                char c = body.charAt(i);
                if (c == '[') {
                    depth++;
                } else if (c == ']') {
                    depth--;
                } else if (c == ',' && depth == 0) {
                    out.add(body.substring(from, i));
                    from = i + 1;
                }
            }
            if (!body.substring(from).isBlank()) {
                out.add(body.substring(from));
            }
            return out;
        }

        private static Object scalar(String s) {
            if (s.startsWith("[") && s.endsWith("]")) {
                List<Object> list = new ArrayList<>();
                for (String p : s.substring(1, s.length() - 1).split(",", -1)) {
                    if (!p.isBlank()) {
                        list.add(scalar(p.trim()));
                    }
                }
                return list;
            }
            if (s.equals("true") || s.equals("false")) {
                return Boolean.valueOf(s);
            }
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException e) {
                return s;
            }
        }

        static String format(Map<String, Object> map, Set<String> integers) {
            List<String> parts = new ArrayList<>();
            map.forEach((k, v) -> parts.add(k + ": " + value(k, v, integers)));
            return "{" + String.join(", ", parts) + "}";
        }

        static String value(String key, Object v, Set<String> integers) {
            if (v instanceof Double d) {
                return number(d, integers.contains(key) || key.equals("idle_sec"));
            }
            if (v instanceof List<?> list) {
                List<String> parts = new ArrayList<>();
                for (Object o : list) {
                    parts.add(o instanceof Double d ? number(d, true) : String.valueOf(o));
                }
                return "[" + String.join(", ", parts) + "]";
            }
            return String.valueOf(v);
        }

        /**
         * @param bare whole numbers without ".0" (counts, seconds, vectors); otherwise keep one
         *     decimal like {@code 0.0}
         */
        private static String number(double d, boolean bare) {
            BigDecimal b = BigDecimal.valueOf(d).stripTrailingZeros();
            if (b.scale() <= 0) {
                return bare ? b.toBigInteger().toString() : b.toBigInteger() + ".0";
            }
            return b.toPlainString();
        }
    }
}
