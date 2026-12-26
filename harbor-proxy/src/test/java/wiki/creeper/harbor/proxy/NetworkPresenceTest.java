package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.account.ConsentPolicy;

class NetworkPresenceTest {
    @Test
    void onlyCurrentConsentQualifies() {
        var terms = ConsentPolicy.TERMS;
        var privacy = ConsentPolicy.PRIVACY;
        assertTrue(ConsentPolicy.current(terms, privacy, true));
        assertFalse(ConsentPolicy.current(terms.minusDays(1), privacy, true));
        assertFalse(ConsentPolicy.current(terms, privacy.minusDays(1), true));
        assertFalse(ConsentPolicy.current(terms, privacy, false));
    }

    @Test
    void noJoinOrQuitOnRejectedReceiptOrLateInsert() {
        var refused = new NetworkPresence.Session(CompletableFuture.completedFuture(-1L));
        assertFalse(refused.entered(refused.row.join()));
        assertFalse(refused.leave());
        var delayed = new NetworkPresence.Session(new CompletableFuture<>());
        assertFalse(delayed.leave());
        delayed.row.complete(41L);
        assertFalse(delayed.entered(delayed.row.join()));
    }

    @Test
    void newlyAcceptedSessionOnlyAnnouncesOnceAcrossMoves() {
        var session = new NetworkPresence.Session(CompletableFuture.completedFuture(7L));
        assertTrue(session.entered(session.row.join()));
        assertFalse(session.entered(session.row.join()));
        assertTrue(session.leave());
        assertFalse(session.leave());
    }
}
