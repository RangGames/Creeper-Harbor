package wiki.creeper.harbor.shop.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.shop.data.SubscriptionCycle;
import wiki.creeper.harbor.shop.data.SubscriptionRepository.Subscription;
import wiki.creeper.harbor.shop.donor.DonorGrace.State;

class SubscriptionCycleTest {
    private static final Instant NOW = Instant.parse("2026-03-01T00:00:00Z");
    private static final Instant NEXT = NOW.plus(Duration.ofDays(31));
    private static final UUID PLAYER = new UUID(1, 2);
    private static final Duration GRACE = Duration.ofDays(3);

    private static SubscriptionCycle first() {
        return SubscriptionCycle.paid(Optional.empty(), PLAYER, DonorTier.FLEET, "r", "a#1", NOW);
    }

    private static PurchaseSql.Row row(String state) {
        return new PurchaseSql.Row("a#1", PLAYER, "subscription", 700, state, 0, 0);
    }

    @Test
    void scheduleWaitsForConfirmedPaymentAndNeverAddsASecondMonth() {
        assertTrue(PaymentProcessor.pendingPayment(List.of()));
        assertTrue(PaymentProcessor.pendingPayment(List.of(row("HELD"), row("RECEIVED"))));
        assertFalse(PaymentProcessor.pendingPayment(List.of(row("GRANTED"))));
        SubscriptionCycle paid = first();
        assertEquals(NOW.plus(Duration.ofDays(30)), paid.subscription().periodEnd());
        SubscriptionCycle corrected = paid.schedule("r", "a", NEXT, null);
        assertEquals(NEXT, corrected.subscription().periodEnd());
        assertEquals(corrected, corrected.schedule("r", "a", NEXT, null));
        assertEquals(corrected, corrected.schedule("r", null, NEXT.plusSeconds(50), null));
        assertEquals(corrected, corrected.schedule("r", "a", null, null));
        assertFalse(corrected.owns("aa"));
    }

    @Test
    void startingEventCanIdentifyTheFirstPaymentWithoutLastPayment() {
        var start =
                WebhookEvent.parse(
                                """
                {"id":"w","type":"recurring-payment.started","subject":{"reference":"r",
                    "initial_payment":{"transaction_id":"a"}}}
                """)
                        .orElseThrow();
        assertEquals("a", start.txId());
        var next =
                WebhookEvent.parse(
                                """
                {"id":"w2","type":"recurring-payment.renewed","subject":{"reference":"r",
                    "initial_payment":{"transaction_id":"a"},"last_payment":{"transaction_id":"b"}}}
                """)
                        .orElseThrow();
        assertEquals("b", next.txId());
    }

    @Test
    void laterPurchaseOwnsRenewalEvenWhenProviderReferenceIsUnchanged() {
        SubscriptionCycle first = first().schedule("r", "a", NEXT, null);
        SubscriptionCycle second =
                SubscriptionCycle.paid(
                        Optional.of(first), PLAYER, DonorTier.FLEET, "r", "b", NOW.plusSeconds(1));
        assertEquals(NEXT.plus(Duration.ofDays(30)), second.subscription().periodEnd());
        assertSame(second, second.reverse("a#1", false));
        assertSame(second, second.reverse("a#1", true));
        assertSame(second, second.schedule("r", "a", NEXT, State.CANCEL_PENDING));
        assertSame(second, second.schedule("old", null, null, State.CANCEL_PENDING));
        assertEquals(State.ENDED, second.reverse("b", false).subscription().state());
    }

    @Test
    void wonDisputeRestoresOnlyTheMatchingUnexpiredSuspensionAndOriginalCancellation() {
        SubscriptionCycle pending = first().schedule("r", "a", null, State.CANCEL_PENDING);
        assertEquals(
                State.CANCEL_PENDING,
                pending.schedule("r", "a", NEXT, null).subscription().state());
        SubscriptionCycle suspended = pending.reverse("a#1", true);
        assertEquals(State.ENDED, suspended.subscription().state());
        assertSame(suspended, suspended.schedule("r", "a", NEXT, State.ACTIVE));
        assertSame(suspended, suspended.restore("wrong", NOW, GRACE));
        SubscriptionCycle restored = suspended.restore("a#1", NOW, GRACE);
        assertEquals(pending, restored);
        assertSame(restored, restored.restore("a#1", NOW, GRACE));
        assertEquals(
                State.ENDED,
                suspended
                        .restore("a#1", NOW.plus(Duration.ofDays(34)), GRACE)
                        .subscription()
                        .state());
        SubscriptionCycle replacement =
                SubscriptionCycle.paid(
                        Optional.of(suspended), PLAYER, DonorTier.HARBOR, "new", "b", NOW);
        assertSame(replacement, replacement.restore("a#1", NOW, GRACE));
        assertEquals(
                State.ENDED,
                pending.reverse("a#1", false).restore("a#1", NOW, GRACE).subscription().state());
    }

    @Test
    void refundDuringDisputeCannotBeUndoneByALateWin() {
        var disputed = first().reverse("a#1", true);
        var refunded = disputed.reverse("a#1", false);
        assertSame(refunded, refunded.restore("a#1", NOW, GRACE));
        assertSame(refunded, refunded.reverse("a#1", false));
        assertEquals(State.ENDED, refunded.subscription().state());
    }

    @Test
    void unknownLegacyOwnerIsPreservedUntilANewPaymentBindsAnExactLine() {
        var old =
                new SubscriptionCycle(
                        new Subscription(PLAYER, DonorTier.HARBOR, "r", State.ACTIVE, NEXT),
                        null,
                        null);
        assertSame(old, old.reverse("unrelated", false));
        assertEquals(
                State.CANCEL_PENDING,
                old.schedule("r", null, null, State.CANCEL_PENDING).subscription().state());
        var next =
                SubscriptionCycle.paid(Optional.of(old), PLAYER, DonorTier.HARBOR, "r", "c", NOW);
        assertEquals("c", next.lineId());
        assertEquals(NEXT.plus(Duration.ofDays(30)), next.subscription().periodEnd());
    }

    @Test
    void onlyNewLinesProduceNotificationsAndFailuresPropagate() throws SQLException {
        var granted = new HashSet<String>();
        var basket = List.of("a", "b");
        assertEquals(basket, PaymentProcessor.changed(basket, granted::add));
        assertEquals(List.of(), PaymentProcessor.changed(basket, granted::add));
        assertEquals(List.of("c"), PaymentProcessor.changed(List.of("b", "c"), granted::add));
        assertThrows(
                SQLException.class,
                () ->
                        PaymentProcessor.changed(
                                basket,
                                line -> {
                                    throw new SQLException("rollback");
                                }));
    }

    @Test
    void literalTransactionPrefixCannotMatchAnotherBasketsLines() {
        assertEquals("tx!_!%!!#%", PurchaseSql.linesPattern("tx_%!"));
    }
}
