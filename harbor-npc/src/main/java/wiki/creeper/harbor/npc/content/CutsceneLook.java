package wiki.creeper.harbor.npc.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Shader look of a cutscene (cutscene {@code look:} and {@code fx:} keys, proposed): letterbox
 * bars, transitions in and out, a color grade, film grain and vignette, and timed presentation
 * cues. Viewers with presentation intensity 0 see the cutscene without it. Defaults are proposed
 * values.
 *
 * <pre>{@code
 * look:
 *   letterbox: true
 *   grade: "#ffb070"        # color grade tint (none: no grade)
 *   grade_strength: 0.45    # 0..1
 *   grain: 0.25             # 0..1
 *   vignette: 0.35          # 0..1
 *   transition: fade        # fade · wipe
 *   fade_in: 12             # ticks
 *   fade_out: 12
 *   fade_color: "#000000"
 * fx:
 *   - {t: 200, cue: flash, color: "#e8fff0", ticks: 14}
 *   - {t: 200, cue: shock, pos: [0, 52, 0], size: 6, color: "#ffe6a8", ticks: 30}
 *   - {t: 200, cue: pillar, pos: [0, 52, 0], size: 0.7, height: 24, color: "#ffe6a8", ticks: 60}
 *   - {t: 200, cue: lighthouse_ignite}   # other cues are passed on (CutsceneCueEvent)
 * }</pre>
 *
 * @param grade RGB tint, or -1 for no grade
 */
public record CutsceneLook(
        boolean letterbox,
        int grade,
        double gradeStrength,
        double grain,
        double vignette,
        boolean wipe,
        int fadeIn,
        int fadeOut,
        int fadeColor,
        List<Cue> cues) {

    /** Built-in cue: a white hot screen flash. */
    public static final String FLASH = "flash";

    /** Built-in cue: an impact frame centered on the camera's view. */
    public static final String IMPACT = "impact";

    /** Built-in cue: a ring spreading over the ground from pos and fading (size = end radius). */
    public static final String SHOCK = "shock";

    /**
     * Built-in cue: a light beam shooting up from pos to height blocks (size = beam radius), then
     * fading.
     */
    public static final String PILLAR = "pillar";

    /** Defaults (proposed values) for a cutscene without a look key. */
    public static final CutsceneLook DEFAULT =
            new CutsceneLook(true, -1, 0, 0.2, 0.3, false, 12, 12, 0x000000, List.of());

    /**
     * Timed presentation cue.
     *
     * @param cue flash, impact, shock, pillar, or a name other modules react to (CutsceneCueEvent)
     * @param color RGB for flash, shock and pillar
     * @param pos where a shock or pillar stands (the cutscene's world)
     * @param size shock end radius or pillar radius (blocks)
     * @param height pillar height (blocks)
     */
    public record Cue(
            int t,
            String cue,
            int color,
            int ticks,
            @Nullable Spot pos,
            double size,
            double height) {}

    private static final Pattern CUE = Pattern.compile("[a-z0-9_]+");

    public CutsceneLook {
        cues = List.copyOf(cues);
    }

    /** Last tick a cue needs (for the cutscene duration). */
    public int end() {
        int end = 0;
        for (Cue c : cues) {
            end = Math.max(end, c.t());
        }
        return end;
    }

    static CutsceneLook parse(Optional<YamlNode> look, List<YamlNode> fx, String world) {
        CutsceneLook d = DEFAULT;
        List<Cue> cues = new ArrayList<>();
        for (YamlNode c : fx) {
            c.allowOnly(Set.of("t", "cue", "color", "ticks", "pos", "size", "height"));
            String cue = c.string("cue");
            if (!CUE.matcher(cue).matches()) {
                c.error("fx cue는 소문자·숫자·밑줄이어야 합니다: '" + cue + "'");
            }
            boolean placed = cue.equals(SHOCK) || cue.equals(PILLAR);
            Spot pos = null;
            if (placed) {
                pos = c.require("pos").flatMap(p -> Spot.parseList(p, world)).orElse(null);
            } else if (c.has("pos") || c.has("size") || c.has("height")) {
                c.error("pos·size·height는 shock·pillar 큐에만 씁니다");
            }
            cues.add(
                    new Cue(
                            c.integer("t", 0, 0, 72_000),
                            cue,
                            color(c, "color", 0xFFFFFF),
                            c.integer("ticks", placed ? 40 : 14, 1, 200),
                            pos,
                            positive(c, "size", cue.equals(PILLAR) ? 0.7 : 6, 32),
                            positive(c, "height", 24, 64)));
        }
        cues.sort(java.util.Comparator.comparingInt(Cue::t));
        if (look.isEmpty()) {
            return new CutsceneLook(
                    d.letterbox,
                    d.grade,
                    d.gradeStrength,
                    d.grain,
                    d.vignette,
                    d.wipe,
                    d.fadeIn,
                    d.fadeOut,
                    d.fadeColor,
                    cues);
        }
        YamlNode n = look.get();
        n.allowOnly(
                Set.of(
                        "letterbox",
                        "grade",
                        "grade_strength",
                        "grain",
                        "vignette",
                        "transition",
                        "fade_in",
                        "fade_out",
                        "fade_color"));
        int grade = color(n, "grade", -1);
        String transition = n.string("transition", "fade");
        if (!transition.equals("fade") && !transition.equals("wipe")) {
            n.error("transition은 fade 또는 wipe여야 합니다: '" + transition + "'");
        }
        return new CutsceneLook(
                n.bool("letterbox", d.letterbox),
                grade,
                ratio(n, "grade_strength", grade < 0 ? 0 : 0.4),
                ratio(n, "grain", d.grain),
                ratio(n, "vignette", d.vignette),
                transition.equals("wipe"),
                n.integer("fade_in", d.fadeIn, 0, 100),
                n.integer("fade_out", d.fadeOut, 0, 100),
                color(n, "fade_color", d.fadeColor),
                cues);
    }

    private static double positive(YamlNode node, String field, double def, double max) {
        double v = node.number(field, def);
        if (v <= 0 || v > max) {
            node.error(field + "는 0보다 크고 " + max + " 이하여야 합니다: " + v);
            return def;
        }
        return v;
    }

    private static double ratio(YamlNode node, String field, double def) {
        double v = node.number(field, def);
        if (v < 0 || v > 1) {
            node.error(field + "는 0~1이어야 합니다: " + v);
            return def;
        }
        return v;
    }

    /** "#rrggbb" color field, or the default when absent. */
    static int color(YamlNode node, String field, int def) {
        Optional<String> raw = node.optString(field);
        if (raw.isEmpty()) {
            return def;
        }
        String s = raw.get();
        if (!s.matches("#[0-9a-fA-F]{6}")) {
            node.error(field + "는 \"#rrggbb\" 색이어야 합니다: '" + s + "'");
            return def;
        }
        return Integer.parseInt(s.substring(1), 16);
    }
}
