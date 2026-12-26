package wiki.creeper.harbor.quest.service;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.data.QuestEntry;

/**
 * Seasonal journey flags are retroactive, but the captain's vault practice starts at acceptance.
 */
final class VaultRecovery {
    private VaultRecovery() {}

    static boolean waiting(@Nullable QuestEntry entry, int season) {
        return entry != null
                && entry.season() == season
                && entry.state() == QuestState.ACTIVE
                && entry.progress().count("work1") == 0;
    }

    static boolean qualifies(@Nullable QuestEntry entry, int season, long latestDig) {
        return entry != null
                && waiting(entry, season)
                && entry.progress().acceptedAt() > 0
                && latestDig >= entry.progress().acceptedAt();
    }
}
