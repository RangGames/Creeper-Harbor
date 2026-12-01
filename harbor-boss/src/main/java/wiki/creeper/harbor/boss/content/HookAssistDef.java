package wiki.creeper.harbor.boss.content;

import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.logic.HookDuties;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Crew duties of the hook phase (proposed): the {@code assist} block of a boss's hook phase. Its
 * presence turns the duties on for that boss; values left out (negative here) take balance.yml
 * {@code boss.hook.assist.*}. An interval of 0 turns that one duty off.
 *
 * <pre>
 * - id: hook
 *   assist:
 *     credit_seconds: 2
 *     snag: {interval: 6, window: 4.5, tension: 0.25, gauge: 0.02, clicks: 2, distance: 4.5, max: 2,
 *            block: minecraft:muddy_mangrove_roots, animation: mud_spit}
 *     harpoon: {gauge: 0.04, cooldown: 2}
 *     pull: {interval: 7, window: 2.5, relief: 0.12, jolt: 0.15, gauge: 0.04}
 * </pre>
 *
 * @param block snag marker block id (null = the balance value or muddy mangrove roots)
 * @param animation rig animation played when a snag is thrown (null = none)
 */
public record HookAssistDef(
        double creditSeconds,
        double snagInterval,
        double snagWindow,
        double snagTension,
        double snagGauge,
        int snagClicks,
        double snagDistance,
        int snagMax,
        @Nullable String block,
        @Nullable String animation,
        double harpoonGauge,
        double harpoonCooldown,
        double pullInterval,
        double pullWindow,
        double pullRelief,
        double pullJolt,
        double pullGauge) {

    private static final String B = "boss.hook.assist.";

    /** Parses the {@code assist} block of a hook phase (errors go to the node). */
    static HookAssistDef parse(YamlNode n) {
        n.allowOnly(Set.of("credit_seconds", "snag", "harpoon", "pull"));
        YamlNode snag =
                section(
                        n,
                        "snag",
                        Set.of(
                                "interval",
                                "window",
                                "tension",
                                "gauge",
                                "clicks",
                                "distance",
                                "max",
                                "block",
                                "animation"));
        YamlNode harpoon = section(n, "harpoon", Set.of("gauge", "cooldown"));
        YamlNode pull = section(n, "pull", Set.of("interval", "window", "relief", "jolt", "gauge"));
        return new HookAssistDef(
                n.number("credit_seconds", -1),
                num(snag, "interval"),
                num(snag, "window"),
                ratio(snag, "tension"),
                ratio(snag, "gauge"),
                snag == null ? -1 : snag.integer("clicks", -1, -1, 20),
                num(snag, "distance"),
                snag == null ? -1 : snag.integer("max", -1, -1, 8),
                snag == null ? null : snag.optString("block").orElse(null),
                snag == null ? null : snag.optString("animation").orElse(null),
                ratio(harpoon, "gauge"),
                num(harpoon, "cooldown"),
                num(pull, "interval"),
                num(pull, "window"),
                ratio(pull, "relief"),
                ratio(pull, "jolt"),
                ratio(pull, "gauge"));
    }

    private static @Nullable YamlNode section(YamlNode n, String key, Set<String> allowed) {
        Optional<YamlNode> s = n.get(key);
        if (s.isEmpty()) {
            return null;
        }
        if (!s.get().isMap()) {
            s.get().error(key + "는 맵이어야 합니다");
            return null;
        }
        s.get().allowOnly(allowed);
        return s.get();
    }

    private static double num(@Nullable YamlNode n, String key) {
        if (n == null) {
            return -1;
        }
        double v = n.number(key, -1);
        if (n.has(key) && v < 0) {
            n.error(key + "는 0 이상이어야 합니다");
        }
        return v;
    }

    private static double ratio(@Nullable YamlNode n, String key) {
        double v = num(n, key);
        if (n != null && v > 1) {
            n.error(key + "는 0~1 사이여야 합니다");
        }
        return v;
    }

    /** Snag marker block id (this boss, then balance, then muddy mangrove roots). */
    public String block(BossBalance bb) {
        String own = block;
        if (own != null) {
            return own;
        }
        return bb.balance().string(B + "snag.block").orElse("minecraft:muddy_mangrove_roots");
    }

    /** Fills values left out from balance.yml {@code boss.hook.assist} (proposed values). */
    public HookDuties.Rules resolve(BossBalance bb) {
        return new HookDuties.Rules(
                ticks(pick(creditSeconds, bb, "credit_seconds", 2)),
                ticks(pick(snagInterval, bb, "snag.interval", 6)),
                ticks(pick(snagWindow, bb, "snag.window", 4.5)),
                pick(snagTension, bb, "snag.tension", 0.25),
                pick(snagGauge, bb, "snag.gauge", 0.02),
                Math.max(1, (int) pick(snagClicks, bb, "snag.clicks", 2)),
                pick(snagDistance, bb, "snag.distance", 4.5),
                (int) pick(snagMax, bb, "snag.max", 2),
                pick(harpoonGauge, bb, "harpoon.gauge", 0.04),
                ticks(pick(harpoonCooldown, bb, "harpoon.cooldown", 2)),
                ticks(pick(pullInterval, bb, "pull.interval", 7)),
                ticks(pick(pullWindow, bb, "pull.window", 2.5)),
                pick(pullRelief, bb, "pull.relief", 0.12),
                pick(pullJolt, bb, "pull.jolt", 0.15),
                pick(pullGauge, bb, "pull.gauge", 0.04));
    }

    private static double pick(double own, BossBalance bb, String key, double fallback) {
        return own >= 0 ? own : Math.max(0, bb.balance().number(B + key, fallback));
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * 20);
    }
}
