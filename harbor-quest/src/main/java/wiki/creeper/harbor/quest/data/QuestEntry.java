package wiki.creeper.harbor.quest.data;

import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.logic.Cycles;
import wiki.creeper.harbor.quest.logic.Progress;

/**
 * In-memory value of one quest_progress row (immutable).
 *
 * @param season the row's season (main quests are carried over, so it may be a past season)
 */
public record QuestEntry(
        QuestId quest, int season, QuestState state, Progress progress, long updatedAt) {

    public QuestEntry(QuestId quest, int season, QuestState state, Progress progress) {
        this(quest, season, state, progress, progress.acceptedAt());
    }

    public boolean current(String key) {
        long time =
                state == QuestState.COMPLETED || progress.acceptedAt() == 0
                        ? updatedAt
                        : progress.acceptedAt();
        return Cycles.matches(progress.cycle(), key, time);
    }

    public QuestEntry withState(QuestState next) {
        return new QuestEntry(quest, season, next, progress, updatedAt);
    }

    public QuestEntry withProgress(Progress next) {
        return new QuestEntry(quest, season, state, next, updatedAt);
    }
}
