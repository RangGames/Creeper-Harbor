package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef.Anchor;
import wiki.creeper.harbor.boss.content.BossDef.Debuff;
import wiki.creeper.harbor.boss.content.BossDef.Effect;
import wiki.creeper.harbor.boss.content.BossDef.PatternDef;
import wiki.creeper.harbor.boss.content.BossDef.Shape;
import wiki.creeper.harbor.boss.content.BossDef.Telegraph;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Parses the {@code patterns:} list of a boss: telegraph, effect, volley, shader look and the
 * counter that sends the boss groggy (proposed). Split from {@link BossDefParser}.
 */
final class BossPatternParser {

    private BossPatternParser() {}

    static List<PatternDef> parsePatterns(YamlNode node) {
        List<PatternDef> patterns = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (YamlNode p : node.list("patterns")) {
            p.allowOnly(
                    Set.of(
                            "id",
                            "name",
                            "animation",
                            "telegraph",
                            "effect",
                            "cooldown",
                            "weight",
                            "charge",
                            "repeat",
                            "expose_weak",
                            "counter",
                            "fx"));
            String id = p.string("id");
            if (!ids.add(id)) {
                p.error("패턴 ID가 겹칩니다: " + id);
            }
            Telegraph telegraph = new Telegraph(Shape.CIRCLE, 3, 0, 0, 0, 0, Anchor.MEMBER);
            Optional<YamlNode> t = p.require("telegraph");
            if (t.isPresent()) {
                YamlNode tn = t.get();
                tn.allowOnly(Set.of("shape", "size", "length", "angle", "inner", "ticks", "at"));
                Shape shape = tn.enumValue("shape", Shape.class).orElse(Shape.CIRCLE);
                double size = tn.number("size");
                if (size <= 0 || size > 64) {
                    tn.error("size는 0~64여야 합니다");
                }
                double length = tn.number("length", shape == Shape.LINE ? 12 : 0);
                double angle = tn.number("angle", shape == Shape.CONE ? 60 : 0);
                double inner = tn.number("inner", shape == Shape.RING ? size / 2 : 0);
                if (shape == Shape.RING && inner >= size) {
                    tn.error("ring의 inner는 size보다 작아야 합니다");
                }
                if (shape == Shape.CONE && (angle <= 0 || angle > 360)) {
                    tn.error("cone angle은 0~360도여야 합니다");
                }
                Anchor at =
                        tn.get("at")
                                .flatMap(n -> n.asEnum(Anchor.class))
                                .orElse(
                                        shape == Shape.LINE || shape == Shape.CONE
                                                ? Anchor.BOSS
                                                : Anchor.MEMBER);
                telegraph =
                        new Telegraph(
                                shape,
                                size,
                                length,
                                angle,
                                inner,
                                tn.integer("ticks", 0, 0, 200),
                                at);
            }
            Effect effect = new Effect(0, 0, Debuff.NONE, 0, 0);
            Optional<YamlNode> e = p.get("effect");
            if (e.isPresent()) {
                YamlNode en = e.get();
                en.allowOnly(
                        Set.of("hull_damage", "knockback", "debuff", "debuff_seconds", "tension"));
                Debuff debuff =
                        en.get("debuff").flatMap(n -> n.asEnum(Debuff.class)).orElse(Debuff.NONE);
                double tension = en.number("tension", 0);
                if (tension < -1 || tension > 1) {
                    en.error("tension은 −1~1이어야 합니다");
                }
                effect =
                        new Effect(
                                en.integer("hull_damage", 0, 0, 100_000),
                                en.number("knockback", 0),
                                debuff,
                                (int) Math.round(en.number("debuff_seconds", 3) * 20),
                                tension);
            }
            int repeat = 1;
            int repeatInterval = 0;
            Optional<YamlNode> r = p.get("repeat");
            if (r.isPresent()) {
                YamlNode rn = r.get();
                rn.allowOnly(Set.of("count", "interval"));
                repeat = rn.integer("count", 1, 1, 12);
                repeatInterval = (int) Math.round(rn.number("interval", 0.5) * 20);
                if (repeat > 1 && repeatInterval < 1) {
                    rn.error("repeat.interval은 0보다 커야 합니다");
                    repeatInterval = 1;
                }
            }
            double exposeWeak = p.number("expose_weak", 0);
            if (exposeWeak < 0 || exposeWeak > 30) {
                p.error("expose_weak는 0~30초여야 합니다");
                exposeWeak = 0;
            }
            patterns.add(
                    new PatternDef(
                            id,
                            p.string("name", id),
                            p.optString("animation").orElse(null),
                            telegraph,
                            effect,
                            (int) Math.round(p.number("cooldown", 6) * 20),
                            p.integer("weight", 1, 1, 1000),
                            p.bool("charge", false),
                            repeat,
                            repeatInterval,
                            (int) Math.round(exposeWeak * 20),
                            parsePatternFx(p),
                            parseCounter(p)));
        }
        return List.copyOf(patterns);
    }

    /** Pattern shader presentation ({@code fx:}, proposed). */
    private static BossDef.PatternFx parsePatternFx(YamlNode p) {
        Optional<YamlNode> f = p.get("fx");
        BossDef.PatternFx d = BossDef.PatternFx.DEFAULT;
        if (f.isEmpty()) {
            return d;
        }
        YamlNode fn = f.get();
        fn.allowOnly(Set.of("telegraph", "impact", "color", "impact_seconds"));
        double seconds = fn.number("impact_seconds", d.impactTicks() / 20.0);
        if (seconds < 0 || seconds > 10) {
            fn.error("impact_seconds는 0~10초여야 합니다");
            seconds = d.impactTicks() / 20.0;
        }
        return new BossDef.PatternFx(
                fn.get("telegraph")
                        .flatMap(n -> n.asEnum(BossDef.TelegraphStyle.class))
                        .orElse(d.telegraph()),
                fn.get("impact")
                        .flatMap(n -> n.asEnum(BossDef.ImpactStyle.class))
                        .orElse(d.impact()),
                BossDefParser.color(fn, "color", -1),
                (int) Math.round(seconds * 20));
    }

    /** Pattern {@code counter:} block (proposed), null when absent. */
    static BossDef.@Nullable Counter parseCounter(YamlNode p) {
        Optional<YamlNode> c = p.get("counter");
        if (c.isEmpty()) {
            return null;
        }
        YamlNode n = c.get();
        n.allowOnly(Set.of("by", "groggy", "hits", "hold", "message"));
        BossDef.CounterBy by =
                n.enumValue("by", BossDef.CounterBy.class).orElse(BossDef.CounterBy.CAPTAIN_DODGE);
        double groggy = n.number("groggy");
        if (groggy <= 0 || groggy > 15) {
            n.error("counter.groggy는 0~15초여야 합니다");
            groggy = 1;
        }
        double hold = n.number("hold", 0);
        if (hold < 0 || hold > 1) {
            n.error("counter.hold는 0~1이어야 합니다");
            hold = 0;
        }
        if (n.has("hold") && by != BossDef.CounterBy.ANCHORS_HOLD) {
            n.error("counter.hold는 by: anchors_hold에만 씁니다");
        }
        if (n.has("hits") && by != BossDef.CounterBy.HARPOON_WEAK) {
            n.error("counter.hits는 by: harpoon_weak에만 씁니다");
        }
        if (by == BossDef.CounterBy.CAPTAIN_DODGE && !p.bool("charge", false)) {
            n.error("by: captain_dodge는 charge: true 패턴에만 씁니다");
        }
        String message = n.optString("message").orElse(null);
        if (message != null && !message.matches("[a-z0-9_]+")) {
            n.error("counter.message는 소문자·숫자·밑줄 키여야 합니다: " + message);
        }
        return new BossDef.Counter(
                by, (int) Math.round(groggy * 20), n.integer("hits", 0, 0, 20), hold, message);
    }
}
