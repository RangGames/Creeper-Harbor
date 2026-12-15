package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * A boss's signature mechanic (proposed): the one thing only this boss does to the arena. One per
 * boss, in bosses/*.yml {@code mechanic:}.
 *
 * <pre>
 * mechanic: {kind: hide, points: [[-6, 0, -8], [6, 0, -8], [0, 0, -14]], interval: 18, window: 6, groggy: 4, power: 18}
 * mechanic: {kind: tilt, patterns: [tentacle_grab, tentacle_frenzy], power: 12, window: 4}
 * </pre>
 *
 * @param points arena points relative to the slot center (holes, shade, lightning rods)
 * @param patterns patterns that trigger it (mud, ice, tilt, spin, rods)
 * @param intervalTicks how often it starts by itself (hide, gravity)
 * @param windowTicks how long it lasts (the find window, a tilt, a gravity zone)
 * @param power its strength: ambush hull damage (hide), cell radius (ice), tilt degrees (tilt),
 *     heat per second (heat), zone radius (gravity), spin degrees (spin), damage share of max HP
 *     (rods), slow seconds (mud)
 * @param groggyTicks groggy window it can earn (hide)
 */
public record BossMechanic(
        Kind kind,
        List<Vec3> points,
        List<String> patterns,
        int intervalTicks,
        int windowTicks,
        double power,
        int groggyTicks) {

    public enum Kind implements Keyed {
        /** Mud piles up where mud lands, slows and finally walls off a cell (shovel it away). */
        MUD,
        /** Hides in one of several holes; harpoon the right one or it ambushes the deck. */
        HIDE,
        /** Its slams break the ice floor (the mechanic lays planks back). */
        ICE,
        /** Grabs the ship and tilts the moving deck; the captain steers against it. */
        TILT,
        /** Standing in the open heats players up until they collapse; shade and food cool. */
        HEAT,
        /** Gravity flips in a zone: players there float and hit its back as a weak point. */
        GRAVITY,
        /** A whirlpool spins the moving deck under the telegraphs. */
        SPIN,
        /** Lightning rods: guard one when it strikes and the bolt hits the boss instead. */
        RODS;

        @Override
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public BossMechanic {
        points = List.copyOf(points);
        patterns = List.copyOf(patterns);
    }

    // ------------------------------------------------------------------ Parsing

    static BossMechanic parse(YamlNode n, List<BossDef.PatternDef> known) {
        n.allowOnly(Set.of("kind", "points", "patterns", "interval", "window", "power", "groggy"));
        Kind kind = n.enumValue("kind", Kind.class).orElse(Kind.MUD);
        List<Vec3> points = new ArrayList<>();
        for (YamlNode p : n.list("points")) {
            List<YamlNode> xyz = p.asList();
            if (xyz.size() != 3) {
                p.error("[x, y, z] 세 값이어야 합니다");
                continue;
            }
            points.add(
                    new Vec3(xyz.get(0).asDouble(), xyz.get(1).asDouble(), xyz.get(2).asDouble()));
        }
        List<String> patterns = new ArrayList<>();
        for (YamlNode p : n.list("patterns")) {
            String id = p.asString();
            if (known.stream().noneMatch(d -> d.id().equals(id))) {
                p.error("mechanic.patterns에 없는 패턴입니다: " + id);
            }
            patterns.add(id);
        }
        double power = n.number("power", 0);
        if (power < 0 || power > 1000) {
            n.error("mechanic.power는 0~1000이어야 합니다");
            power = 0;
        }
        int interval = (int) Math.round(n.number("interval", 0) * 20);
        int window = (int) Math.round(n.number("window", 0) * 20);
        int groggy = (int) Math.round(n.number("groggy", 0) * 20);
        switch (kind) {
            case HIDE -> {
                if (points.size() < 2) {
                    n.error("hide는 숨을 구멍(points)이 둘 이상 있어야 합니다");
                }
                if (interval <= 0 || window <= 0) {
                    n.error("hide는 interval·window가 있어야 합니다");
                }
            }
            case RODS -> {
                if (points.isEmpty()) {
                    n.error("rods는 피뢰침 자리(points)가 있어야 합니다");
                }
            }
            case GRAVITY -> {
                if (interval <= 0 || window <= 0) {
                    n.error("gravity는 interval·window가 있어야 합니다");
                }
            }
            case MUD, ICE, TILT, SPIN -> {
                if (patterns.isEmpty()) {
                    n.error(kind.key() + "는 이 장치를 일으키는 patterns가 있어야 합니다");
                }
            }
            case HEAT -> {
                // Shade points are optional
            }
        }
        return new BossMechanic(kind, points, patterns, interval, window, power, groggy);
    }

    /** Whether this pattern sets the mechanic off. */
    public boolean triggeredBy(String patternId) {
        return patterns.contains(patternId);
    }
}
