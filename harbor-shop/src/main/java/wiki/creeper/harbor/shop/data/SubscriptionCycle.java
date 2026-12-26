package wiki.creeper.harbor.shop.data;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.shop.data.SubscriptionRepository.Subscription;
import wiki.creeper.harbor.shop.donor.DonorGrace;
import wiki.creeper.harbor.shop.donor.DonorGrace.State;

/** One paid period. A provider schedule may refine its end but never adds another month. */
public record SubscriptionCycle(
        Subscription subscription, @Nullable String lineId, @Nullable State suspended) {

    private static final Duration MONTH = Duration.ofDays(30);

    public static SubscriptionCycle paid(
            Optional<SubscriptionCycle> previous,
            UUID player,
            DonorTier tier,
            @Nullable String reference,
            String line,
            Instant now) {
        var prior =
                previous.map(SubscriptionCycle::subscription).filter(s -> s.state() != State.ENDED);
        String recurring =
                reference != null ? reference : prior.map(Subscription::recurringId).orElse(null);
        Instant end =
                DonorGrace.renewedEnd(prior.map(Subscription::periodEnd).orElse(null), now, MONTH);
        return new SubscriptionCycle(
                new Subscription(player, tier, recurring, State.ACTIVE, end), line, null);
    }

    public boolean owns(String transaction) {
        return lineId != null
                && (lineId.equals(transaction) || lineId.startsWith(transaction + "#"));
    }

    /**
     * Only apply a schedule to the corresponding confirmed payment. Never reopen an ended period.
     */
    public SubscriptionCycle schedule(
            String reference,
            @Nullable String transaction,
            @Nullable Instant next,
            @Nullable State requested) {
        if (subscription.state() == State.ENDED
                || (subscription.recurringId() != null
                        && !reference.equals(subscription.recurringId()))
                || (transaction != null && lineId != null && !owns(transaction))) return this;
        // Uncorrelated events can cancel or resume the same reference, never grant time.
        if (transaction == null && !reference.equals(subscription.recurringId())) return this;
        Instant end =
                next != null && transaction != null && owns(transaction)
                        ? next
                        : subscription.periodEnd();
        State state = requested == null ? subscription.state() : requested;
        return new SubscriptionCycle(
                new Subscription(subscription.player(), subscription.tier(), reference, state, end),
                lineId,
                null);
    }

    /** A legacy period with no verified owner must never be revoked by guessing from the UUID. */
    public SubscriptionCycle reverse(String line, boolean dispute) {
        if (!line.equals(lineId)) return this;
        if (subscription.state() == State.ENDED) {
            // A final refund supersedes a pending dispute, with no second debit.
            return !dispute && suspended != null ? withState(State.ENDED, null) : this;
        }
        return withState(State.ENDED, dispute ? subscription.state() : null);
    }

    public SubscriptionCycle restore(String line, Instant now, Duration grace) {
        if (suspended == null
                || !Objects.equals(lineId, line)
                || subscription.state() != State.ENDED) return this;
        State state =
                DonorGrace.shouldEnd(suspended, subscription.periodEnd(), now, grace)
                        ? State.ENDED
                        : suspended;
        return withState(state, null);
    }

    private SubscriptionCycle withState(State state, @Nullable State prior) {
        return new SubscriptionCycle(
                new Subscription(
                        subscription.player(),
                        subscription.tier(),
                        subscription.recurringId(),
                        state,
                        subscription.periodEnd()),
                lineId,
                prior);
    }
}
