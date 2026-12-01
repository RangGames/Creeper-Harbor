package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import wiki.creeper.harbor.boss.content.BossDef.PatternDef;
import wiki.creeper.harbor.boss.content.BossDef.PhaseDef;
import wiki.creeper.harbor.boss.content.BossDef.PhaseKind;
import wiki.creeper.harbor.boss.content.BossDef.Qte;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Parses the {@code phases:} list of a boss with the counter-phase HP stages (proposed). Split from
 * {@link BossDefParser}.
 */
final class BossPhaseParser {

    private BossPhaseParser() {}

    static List<PhaseDef> parsePhases(
            YamlNode node, List<PatternDef> patterns, BossDef.FxTheme theme) {
        Set<String> patternIds = new HashSet<>();
        patterns.forEach(p -> patternIds.add(p.id()));
        Set<String> used = new HashSet<>();
        List<PhaseDef> phases = new ArrayList<>();
        for (YamlNode p : node.list("phases")) {
            if (p.has("enrage")) {
                p.error("enrage는 stages로 바뀌었습니다: stages: [{hp_below: 0.5, enraged: true, …}]");
            }
            p.allowOnly(
                    Set.of(
                            "id",
                            "enter",
                            "patterns",
                            "pattern_gap",
                            "weak_interval",
                            "weak_seconds",
                            "hook_seconds",
                            "qte",
                            "stages",
                            "enrage",
                            "assist"));
            PhaseKind kind = p.enumValue("id", PhaseKind.class).orElse(PhaseKind.COUNTER);
            double hpBelow = 0;
            Optional<YamlNode> enter = p.get("enter");
            if (enter.isPresent()) {
                enter.get().allowOnly(Set.of("hp_below"));
                hpBelow = enter.get().number("hp_below", 0);
                if (hpBelow < 0 || hpBelow >= 1) {
                    enter.get().error("hp_below는 0~1 사이여야 합니다");
                }
            }
            used.addAll(ids(p, "patterns", patternIds));
            Qte qte = Qte.DEFAULT;
            Optional<YamlNode> q = p.get("qte");
            if (q.isPresent()) {
                YamlNode qn = q.get();
                qn.allowOnly(Set.of("rounds", "inputs", "window_seconds", "pass"));
                double pass = qn.number("pass", 0);
                if (pass < 0 || pass > 1) {
                    qn.error("pass는 0~1이어야 합니다");
                }
                qte =
                        new Qte(
                                qn.integer("rounds", 0, 0, 9),
                                qn.integer("inputs", 0, 0, 12),
                                (int) Math.round(qn.number("window_seconds", 0) * 20),
                                pass);
            }
            List<BossDef.Stage> stages = List.of();
            if (p.has("stages")) {
                if (kind != PhaseKind.COUNTER) {
                    p.error("stages는 counter 페이즈에만 씁니다");
                }
                stages = parseStages(p, patternIds, used, theme);
            }
            HookAssistDef assist = p.get("assist").map(HookAssistDef::parse).orElse(null);
            if (assist != null && kind != PhaseKind.HOOK) {
                p.error("assist는 hook 페이즈에만 씁니다");
            }
            phases.add(
                    new PhaseDef(
                            kind,
                            hpBelow,
                            p.strings("patterns"),
                            (int) Math.round(p.number("pattern_gap", 0) * 20),
                            (int) Math.round(p.number("weak_interval", 0) * 20),
                            (int) Math.round(p.number("weak_seconds", 0) * 20),
                            (int) Math.round(p.number("hook_seconds", 0) * 20),
                            qte,
                            stages,
                            assist));
        }
        List<PhaseKind> order = phases.stream().map(PhaseDef::kind).toList();
        if (!order.equals(List.of(PhaseKind.HOOK, PhaseKind.COUNTER, PhaseKind.FINAL_TUG))) {
            node.error("phases는 hook, counter, final_tug 순서로 하나씩 있어야 합니다: " + order);
        } else if (phases.get(2).hpBelow() <= 0) {
            node.error("final_tug에는 enter.hp_below가 있어야 합니다");
        } else {
            List<BossDef.Stage> stages = phases.get(1).stages();
            if (!stages.isEmpty() && stages.getLast().hpBelow() <= phases.get(2).hpBelow()) {
                node.error("counter stages의 hp_below는 final_tug enter.hp_below보다 커야 합니다");
            }
        }
        for (PatternDef pattern : patterns) {
            if (!used.contains(pattern.id())) {
                node.error("어느 페이즈에서도 쓰지 않는 패턴입니다: " + pattern.id());
            }
        }
        return List.copyOf(phases);
    }

    /** Counter-phase HP stages (proposed), in order of falling HP. */
    private static List<BossDef.Stage> parseStages(
            YamlNode phase, Set<String> patternIds, Set<String> used, BossDef.FxTheme theme) {
        List<BossDef.Stage> out = new ArrayList<>();
        double prev = 1;
        for (YamlNode n : phase.list("stages")) {
            n.allowOnly(
                    Set.of(
                            "hp_below",
                            "patterns",
                            "remove",
                            "pattern_gap",
                            "weak_interval",
                            "pause",
                            "message",
                            "enraged",
                            "fx"));
            double below = n.number("hp_below");
            if (below <= 0 || below >= 1) {
                n.error("stages.hp_below는 0~1 사이여야 합니다");
            } else if (below >= prev) {
                n.error("stages는 hp_below가 큰 것부터 작아지는 순서여야 합니다");
            }
            prev = below;
            List<String> add = ids(n, "patterns", patternIds);
            used.addAll(add);
            List<String> remove = ids(n, "remove", patternIds);
            double pause = n.number("pause", -1);
            if (pause > 30) {
                n.error("stages.pause는 0~30초여야 합니다");
                pause = -1;
            }
            String message = n.optString("message").orElse(null);
            if (message != null && !message.matches("[a-z0-9_]+")) {
                n.error("stages.message는 소문자·숫자·밑줄 키여야 합니다: " + message);
            }
            BossDef.FxTheme fx = n.get("fx").map(f -> BossDefParser.theme(f, theme)).orElse(null);
            out.add(
                    new BossDef.Stage(
                            below,
                            add,
                            remove,
                            (int) Math.round(n.number("pattern_gap", 0) * 20),
                            (int) Math.round(n.number("weak_interval", 0) * 20),
                            pause < 0 ? -1 : (int) Math.round(pause * 20),
                            message,
                            n.bool("enraged", false),
                            fx));
        }
        return out;
    }

    /** A list of pattern IDs that must exist. */
    private static List<String> ids(YamlNode node, String key, Set<String> patternIds) {
        List<String> ids = node.strings(key);
        for (int i = 0; i < ids.size(); i++) {
            if (!patternIds.contains(ids.get(i))) {
                node.list(key).get(i).error("patterns에 없는 패턴입니다: " + ids.get(i));
            }
        }
        return List.copyOf(ids);
    }
}
