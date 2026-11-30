package wiki.creeper.harbor.quest.content;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Story shader presentation (story_fx.yml, proposed; all proposed values): the harbor lighthouse
 * (dark before the climax, a sweeping beam once the server flag is set, the ignition burst) and the
 * celebration beats of chapter clears and chronicle pieces.
 */
public record StoryFxRules(Lighthouse lighthouse, Beat chapter, Beat chronicle) {

    public static final ContentType.Single<StoryFxRules> TYPE =
            new ContentType.Single<>("quest_story_fx", "story_fx.yml", false, StoryFxRules::parse);

    /**
     * @param world content world ID (balance.yml world_alias)
     * @param radius players within this distance (blocks) of the lamp see it
     * @param flag server flag that lights it
     * @param periodTicks one turn of the beam (a divisor of 24000 keeps the sweep seamless)
     * @param reach beam length (blocks, 64 .. 1024)
     * @param cutscene climax cutscene: its viewers see the lamp dark until its {@code
     *     lighthouse_ignite} cue
     */
    public record Lighthouse(
            boolean enabled,
            String world,
            double x,
            double y,
            double z,
            double radius,
            String flag,
            int darkColor,
            double darkStrength,
            int beamColor,
            double strength,
            int periodTicks,
            double reach,
            HarborId cutscene,
            Ignite ignite) {}

    /**
     * Ignition burst.
     *
     * @param shockRadius shock ring on the sea (blocks)
     * @param impactTicks impact frame length (0: none)
     */
    public record Ignite(
            int ticks, double radius, int color, double shockRadius, int impactTicks) {}

    /** A celebration screen moment. */
    public record Beat(boolean enabled, int color, int ticks) {}

    static StoryFxRules parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(Set.of("lighthouse", "beats"));
        YamlNode beats = node.get("beats").orElse(node);
        if (node.has("beats")) {
            beats.allowOnly(Set.of("chapter", "chronicle"));
        }
        return new StoryFxRules(
                lighthouse(node.get("lighthouse"), ctx),
                beat(beats.get("chapter"), 0xFFD36B, 80),
                beat(beats.get("chronicle"), 0x9FE8FF, 56));
    }

    private static final HarborId CLIMAX = HarborId.parse("cutscene/climax_lighthouse");

    private static Lighthouse lighthouse(Optional<YamlNode> opt, ParseContext ctx) {
        if (opt.isEmpty()) {
            return new Lighthouse(
                    false,
                    "harbor_main",
                    0,
                    0,
                    0,
                    0,
                    "climax_done",
                    0,
                    0,
                    0,
                    0,
                    240,
                    384,
                    CLIMAX,
                    new Ignite(90, 28, 0xFFFFFF, 120, 8));
        }
        YamlNode n = opt.get();
        n.allowOnly(
                Set.of(
                        "enabled",
                        "world",
                        "lamp",
                        "radius",
                        "flag",
                        "dark_color",
                        "dark_strength",
                        "beam_color",
                        "strength",
                        "period_ticks",
                        "reach",
                        "cutscene",
                        "ignite"));
        double[] lamp = {0, 0, 0};
        List<YamlNode> l = n.list("lamp");
        if (l.size() != 3) {
            n.error("lamp는 [x, y, z]여야 합니다");
        } else {
            for (int i = 0; i < 3; i++) {
                lamp[i] = l.get(i).asDouble();
            }
        }
        int period = n.integer("period_ticks", 240, 20, 4095);
        if (24_000 % period != 0) {
            n.error("period_ticks는 24000의 약수여야 빛줄기가 끊기지 않습니다: " + period);
        }
        YamlNode ig = n.get("ignite").orElse(n);
        if (n.has("ignite")) {
            ig.allowOnly(Set.of("ticks", "radius", "color", "shock_radius", "impact_ticks"));
        }
        Ignite ignite =
                new Ignite(
                        ig.integer("ticks", 90, 10, 400),
                        ig.number("radius", 28),
                        color(ig, "color", 0xD8FFE6),
                        ig.number("shock_radius", 120),
                        ig.integer("impact_ticks", 8, 0, 40));
        double reach = n.number("reach", 384);
        if (reach < 64 || reach > 1024) {
            n.error("reach는 64~1024여야 합니다: " + reach);
        }
        HarborId cutscene = CLIMAX;
        Optional<YamlNode> cs = n.get("cutscene");
        if (cs.isPresent()) {
            cutscene = cs.get().asId("cutscene/").orElse(CLIMAX);
            ctx.ref("cutscene", cutscene, cs.get().pos());
        }
        return new Lighthouse(
                n.bool("enabled", true),
                n.string("world", "harbor_main"),
                lamp[0],
                lamp[1],
                lamp[2],
                n.number("radius", 640),
                n.string("flag", "climax_done"),
                color(n, "dark_color", 0x6F8A4A),
                ratio(n, "dark_strength", 0.6),
                color(n, "beam_color", 0x5DFFA0),
                ratio(n, "strength", 1.0),
                period,
                reach,
                cutscene,
                ignite);
    }

    private static Beat beat(Optional<YamlNode> opt, int color, int ticks) {
        if (opt.isEmpty()) {
            return new Beat(true, color, ticks);
        }
        YamlNode n = opt.get();
        n.allowOnly(Set.of("enabled", "color", "ticks"));
        return new Beat(
                n.bool("enabled", true),
                color(n, "color", color),
                n.integer("ticks", ticks, 10, 400));
    }

    private static double ratio(YamlNode node, String field, double def) {
        double v = node.number(field, def);
        if (v < 0 || v > 1) {
            node.error(field + "는 0~1이어야 합니다: " + v);
            return def;
        }
        return v;
    }

    private static int color(YamlNode node, String field, int def) {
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
