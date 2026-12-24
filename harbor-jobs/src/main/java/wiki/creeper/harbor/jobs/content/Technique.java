package wiki.creeper.harbor.jobs.content;

import java.util.ArrayList;
import java.util.List;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.jobs.api.Practice;

/** Proposed signature techniques. Combat and help share the same validated effect definitions. */
public record Technique(
        Practice track,
        int duration,
        int cooldown,
        int step,
        List<Integer> goals,
        List<SkillNode.Effect> active,
        List<SkillNode.Effect> third,
        List<SkillNode.Effect> mastery) {

    public static Technique read(Balance b, Practice track) {
        String path = "jobs.techniques." + track.key() + ".";
        var spec =
                new Technique(
                        track,
                        b.integer(path + "duration_s", 0),
                        b.integer(path + "cooldown_s", 0),
                        b.integer(path + "step_s", 0),
                        List.of(
                                b.integer(path + "goals.first", 0),
                                b.integer(path + "goals.second", 0),
                                b.integer(path + "goals.master", 0)),
                        effects(b, path + "active"),
                        effects(b, path + "third"),
                        effects(b, path + "mastery"));
        if (spec.duration <= 0
                || spec.step <= 0
                || spec.cooldown < (long) spec.duration + (long) spec.step * spec.goals.size()
                || spec.goals.getFirst() <= 0
                || spec.goals.getFirst() >= spec.goals.get(1)
                || spec.goals.get(1) >= spec.goals.getLast()
                || spec.active.isEmpty()
                || spec.mastery.isEmpty()
                || (track == Practice.ROD) != spec.third.isEmpty()) {
            throw new IllegalArgumentException(path + "지속 시간, 재사용 대기, 숙련 단계, 기술 효과를 확인하세요.");
        }
        return spec;
    }

    private static List<SkillNode.Effect> effects(Balance b, String path) {
        var list = new ArrayList<SkillNode.Effect>();
        for (String key : b.keys(path)) {
            double value = b.number(path + "." + key, Double.NaN);
            if (!Double.isFinite(value) || value == 0)
                throw new IllegalArgumentException(path + "." + key);
            list.add(new SkillNode.Effect(StatKey.of(key), Modifier.Op.ADD, value));
        }
        return List.copyOf(list);
    }

    public int stage(int count) {
        int stage = 0;
        while (stage < goals.size() && count >= goals.get(stage)) stage++;
        return stage;
    }

    public int durationAt(int count) {
        return duration + step * stage(count);
    }

    public List<SkillNode.Effect> effectsAt(int tier) {
        if (tier < 3 || third.isEmpty()) return active;
        var effects = new ArrayList<>(active);
        effects.addAll(third);
        return List.copyOf(effects);
    }
}
