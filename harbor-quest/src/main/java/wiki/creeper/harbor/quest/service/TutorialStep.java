package wiki.creeper.harbor.quest.service;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.data.QuestEntry;

/**
 * Permanent milestones come from quest progress and real gameplay events. Fishing hints are
 * transient.
 */
enum TutorialStep {
    MEET(1),
    WEAR(1),
    TOOLS(1),
    DEPART(1),
    DOCK(1),
    INTRO(2),
    RESUME(2),
    BAWI(3),
    HANSOL(4),
    CAST(5),
    WAIT(5),
    BITE(5),
    REEL(5),
    SELL(6),
    DONE(7);

    private static final NpcId GUILD = NpcId.parse("npc/bawi");
    private static final NpcId PORT = NpcId.parse("npc/hansol");

    @Nullable NpcId destination() {
        return switch (this) {
            case MEET, TOOLS -> ReoIntro.REO;
            case BAWI -> GUILD;
            case HANSOL -> PORT;
            default -> null;
        };
    }

    final int number;

    TutorialStep(int number) {
        this.number = number;
    }

    String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    static TutorialStep lobby(boolean started, boolean met, boolean dressed, boolean supplied) {
        if (!started || supplied) return DEPART;
        if (!met) return MEET;
        return dressed ? TOOLS : WEAR;
    }

    // Only the action depends on the current server or a transient fishing session.
    record Display(TutorialStep milestone, TutorialStep action) {
        int completed() {
            return milestone.number - 1;
        }

        Display atDock() {
            return milestone == DONE ? this : new Display(milestone, DOCK);
        }

        Display interrupted() {
            return action == INTRO ? new Display(milestone, RESUME) : this;
        }
    }

    static boolean dedicatedDock(String server, String housing, String mainland) {
        return server.equals(housing) && !server.equals(mainland);
    }

    static Display resolve(
            @Nullable TutorialStep preparation,
            @Nullable QuestEntry drift,
            boolean caught,
            boolean sold,
            SessionState fishing) {
        TutorialStep milestone = milestone(preparation, drift, caught, sold);
        if (preparation != null && milestone.number > 1 && milestone != DONE) {
            // Starting Reo's optional kit after sailing must not rewind the story or force the
            // player to depart before finishing the outfit and remaining tools.
            TutorialStep action =
                    preparation == WEAR || preparation == TOOLS ? preparation : DEPART;
            return new Display(milestone, action);
        }
        if (milestone != CAST && milestone != SELL) return new Display(milestone, milestone);
        TutorialStep hint =
                switch (fishing) {
                    case CAST, WAITING -> WAIT;
                    case BITE -> BITE;
                    case HOOKED, MINIGAME -> REEL;
                    default -> milestone;
                };
        return new Display(milestone, hint);
    }

    static boolean greetedGuild(@Nullable QuestEntry before, @Nullable QuestEntry after) {
        return before != null
                && before.state() == QuestState.ACTIVE
                && after != null
                && after.state() == QuestState.ACTIVE
                && milestone(null, before, false, false) == BAWI
                && milestone(null, after, false, false) == HANSOL;
    }

    private static TutorialStep milestone(
            @Nullable TutorialStep preparation,
            @Nullable QuestEntry drift,
            boolean caught,
            boolean sold) {
        if (sold) return DONE;
        if (caught) return SELL;
        if (drift == null) return preparation == null ? INTRO : preparation;
        if (drift.state() == QuestState.COMPLETED) return CAST;
        if (drift.progress().count("meet_bawi") > 0) return HANSOL;
        return drift.progress().count("wake") > 0 ? BAWI : INTRO;
    }
}
