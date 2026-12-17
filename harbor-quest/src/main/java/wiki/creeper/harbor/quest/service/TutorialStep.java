package wiki.creeper.harbor.quest.service;

import wiki.creeper.harbor.fishing.api.SessionState;

/**
 * Permanent milestones come from quest progress and real gameplay events. Fishing hints are
 * transient.
 */
enum TutorialStep {
    DEPART(1),
    INTRO(2),
    BAWI(3),
    HANSOL(4),
    CAST(5),
    WAIT(5),
    BITE(5),
    REEL(5),
    SELL(6),
    DONE(7);

    final int number;

    TutorialStep(int number) {
        this.number = number;
    }

    String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    static TutorialStep resolve(
            boolean lobby,
            boolean awake,
            boolean met,
            boolean reported,
            boolean caught,
            boolean sold,
            SessionState fishing) {
        if (sold) return DONE;
        if (lobby) return DEPART;
        if (!reported) {
            if (!awake) return INTRO;
            return met ? HANSOL : BAWI;
        }
        return switch (fishing) {
            case CAST, WAITING -> WAIT;
            case BITE -> BITE;
            case HOOKED, MINIGAME -> REEL;
            default -> caught ? SELL : CAST;
        };
    }
}
