package wiki.creeper.harbor.world.housing;

import java.util.List;

/** Current plot milestones (proposed). No counters to farm by repeatedly removing decorations. */
record DockProgress(List<Goal> goals) {
    record Goal(String key, int value, int target) {
        boolean done() {
            return value >= target;
        }
    }

    static DockProgress of(
            String name,
            String greeting,
            int tanks,
            int size,
            int visits,
            int likes,
            int maxSize,
            int visitGoal,
            int likeGoal) {
        return new DockProgress(
                List.of(
                        new Goal("name", name.isBlank() ? 0 : 1, 1),
                        new Goal("greeting", greeting.isBlank() ? 0 : 1, 1),
                        new Goal("tank", tanks, 1),
                        new Goal("size", size, Math.max(1, maxSize)),
                        new Goal("visits", visits, Math.max(1, visitGoal)),
                        new Goal("likes", likes, Math.max(1, likeGoal))));
    }

    int level() {
        return 1 + (int) goals.stream().filter(Goal::done).count();
    }

    String bar() {
        int count = level() - 1;
        return "◆".repeat(count) + "◇".repeat(goals.size() - count);
    }
}
