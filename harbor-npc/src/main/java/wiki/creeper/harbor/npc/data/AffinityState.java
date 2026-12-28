package wiki.creeper.harbor.npc.data;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FlagService.Marker;

/**
 * Affinity state toward one NPC (one npc_affinity row).
 *
 * @param giftDay game date of the last gift
 * @param giftsToday gifts given on giftDay
 * @param greetDay date of the last first-talk reward
 * @param dialogClaims one-time grants awaiting a successful save and a flag cache refresh
 */
public record AffinityState(
        int points,
        @Nullable LocalDate giftDay,
        int giftsToday,
        @Nullable LocalDate greetDay,
        Set<Marker> dialogClaims) {
    public AffinityState {
        dialogClaims = Set.copyOf(dialogClaims);
    }

    public AffinityState(
            int points, @Nullable LocalDate giftDay, int giftsToday, @Nullable LocalDate greetDay) {
        this(points, giftDay, giftsToday, greetDay, Set.of());
    }

    public AffinityState claimed(Set<Marker> claims) {
        var next = new HashSet<>(dialogClaims);
        next.addAll(claims);
        return new AffinityState(points, giftDay, giftsToday, greetDay, next);
    }

    public AffinityState published(Set<Marker> claims) {
        var next = new HashSet<>(dialogClaims);
        next.removeAll(claims);
        return new AffinityState(points, giftDay, giftsToday, greetDay, next);
    }

    public static final AffinityState EMPTY = new AffinityState(0, null, 0, null);

    public AffinityState withPoints(int newPoints) {
        return new AffinityState(newPoints, giftDay, giftsToday, greetDay, dialogClaims);
    }

    public int giftsOn(LocalDate day) {
        return day.equals(giftDay) ? giftsToday : 0;
    }

    public AffinityState gifted(LocalDate day) {
        return new AffinityState(points, day, giftsOn(day) + 1, greetDay, dialogClaims);
    }

    public boolean greetedOn(LocalDate day) {
        return day.equals(greetDay);
    }

    public AffinityState greeted(LocalDate day) {
        return new AffinityState(points, giftDay, giftsToday, day, dialogClaims);
    }
}
