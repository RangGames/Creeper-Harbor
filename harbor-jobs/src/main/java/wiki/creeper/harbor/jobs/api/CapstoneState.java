package wiki.creeper.harbor.jobs.api;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.time.HarborTime;

/**
 * Capstone state.
 *
 * @param node owned capstone node (empty if none)
 * @param cooldownLeft remaining cooldown
 * @param weeklyUsesLeft uses left this week (-1 for capstones without a weekly limit)
 */
public record CapstoneState(Optional<SkillId> node, Duration cooldownLeft, int weeklyUsesLeft) {

    /** Keep official season keys. Before launch use the negative local date of the next reset. */
    public static int weekKey(HarborTime time) {
        int week = time.seasonWeek();
        return week > 0
                ? week
                : -Math.toIntExact(time.nextWeeklyReset().toLocalDate().toEpochDay());
    }

    /** Week zero identifies the original, undated preseason ledger entry. */
    public static String bigDealRef(UUID player, int season, int week) {
        return "bigdeal:" + player + ":" + season + ":" + week;
    }
}
