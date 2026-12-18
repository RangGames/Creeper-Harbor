package wiki.creeper.harbor.shop.pass;

import java.util.List;
import wiki.creeper.harbor.common.time.HarborTime;

/** Threshold crossings are the completion flags. The counters and XP share one atomic save. */
public record PassMissions(
        long revision,
        long day,
        long week,
        int dailyFish,
        int dailyUncommon,
        int weeklyFish,
        int weeklyUncommon,
        int days) {
    public static final PassMissions EMPTY = new PassMissions(0, 0, 0, 0, 0, 0, 0, 0);

    public enum Goal {
        FIRST("first", false, 1),
        HAUL("haul", false, 10),
        FIND("find", false, 2),
        REGULAR("regular", true, 3),
        FLEET("fleet", true, 70),
        TROPHY("trophy", true, 12);

        private final String key;
        private final boolean weekly;
        private final int target;

        Goal(String key, boolean weekly, int target) {
            this.key = key;
            this.weekly = weekly;
            this.target = target;
        }

        public String key() {
            return key;
        }

        public boolean weekly() {
            return weekly;
        }

        public int target() {
            return target;
        }

        public int count(PassMissions m) {
            return Math.min(
                    target,
                    switch (this) {
                        case FIRST, HAUL -> m.dailyFish;
                        case FIND -> m.dailyUncommon;
                        case REGULAR -> m.days;
                        case FLEET -> m.weeklyFish;
                        case TROPHY -> m.weeklyUncommon;
                    });
        }

        public boolean done(PassMissions m) {
            return count(m) >= target;
        }
    }

    public PassMissions current(HarborTime time) {
        long today = time.gameDay().toEpochDay();
        long monday = time.nextWeeklyReset().toLocalDate().minusWeeks(1).toEpochDay();
        if (today == day && monday == week) return this;
        return new PassMissions(
                revision,
                today,
                monday,
                today == day ? dailyFish : 0,
                today == day ? dailyUncommon : 0,
                monday == week ? weeklyFish : 0,
                monday == week ? weeklyUncommon : 0,
                monday == week ? days : 0);
    }

    public PassMissions caught(boolean uncommon) {
        int rare = uncommon ? 1 : 0;
        var next =
                new PassMissions(
                        revision,
                        day,
                        week,
                        Math.min(Goal.HAUL.target(), dailyFish + 1),
                        Math.min(Goal.FIND.target(), dailyUncommon + rare),
                        Math.min(Goal.FLEET.target(), weeklyFish + 1),
                        Math.min(Goal.TROPHY.target(), weeklyUncommon + rare),
                        Math.min(Goal.REGULAR.target(), days + (dailyFish == 0 ? 1 : 0)));
        if (equals(next)) return this;
        return new PassMissions(
                revision + 1,
                day,
                week,
                next.dailyFish,
                next.dailyUncommon,
                next.weeklyFish,
                next.weeklyUncommon,
                next.days);
    }

    public List<Goal> completedSince(PassMissions before) {
        return java.util.Arrays.stream(Goal.values())
                .filter(g -> g.done(this) && !g.done(before))
                .toList();
    }
}
