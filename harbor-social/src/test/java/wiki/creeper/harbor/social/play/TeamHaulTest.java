package wiki.creeper.harbor.social.play;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.social.play.TeamHaul.Result.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class TeamHaulTest {
    private final UUID host = UUID.randomUUID();
    private final UUID helper = UUID.randomUUID();
    private final TeamHaul haul = new TeamHaul(host, "대구", 24, 30_000L, 15_000L);

    @Test
    void hostAndOneHelperCanWinOnlyByActingInEachRound() {
        assertFalse(haul.start(host, 1));
        assertTrue(haul.join(helper, 2));
        assertFalse(haul.start(helper, 3));
        assertTrue(haul.start(host, 4));
        assertFalse(haul.join(UUID.randomUUID(), 5));
        for (int i = 1; i <= TeamHaul.STAGES; i++) {
            assertEquals(i, haul.stage());
            assertEquals(READY, haul.move(host, haul.token, i, haul.target(host), 6));
            assertEquals(STALE, haul.move(host, haul.token, i, haul.target(host), 7));
            assertEquals(
                    i == TeamHaul.STAGES ? LANDED : NEXT,
                    haul.move(helper, haul.token, i, haul.target(helper), 8));
            assertEquals(STALE, haul.move(helper, haul.token, i, 0, 9));
        }
        assertEquals(STALE, haul.move(host, haul.token, haul.stage(), 0, 10));
    }

    @Test
    void rosterDoesNotAcceptSpectatorsOrDuplicateCrew() {
        assertFalse(haul.join(host, 1));
        assertFalse(haul.leaveLobby(host));
        assertTrue(haul.join(helper, 1));
        assertFalse(haul.join(helper, 1));
        assertTrue(haul.leaveLobby(helper));
        assertTrue(haul.join(helper, 1));
        assertTrue(haul.join(UUID.randomUUID(), 1));
        assertTrue(haul.join(UUID.randomUUID(), 1));
        assertFalse(haul.join(UUID.randomUUID(), 1));
        assertTrue(haul.start(host, 1));
        assertFalse(haul.leaveLobby(helper));
        assertEquals(STALE, haul.move(UUID.randomUUID(), haul.token, 1, 0, 2));
        assertEquals(STALE, haul.move(host, "previous", 1, 0, 2));
        assertEquals(STALE, haul.move(host, haul.token, 2, 0, 2));
        assertEquals(STALE, haul.move(host, haul.token, 1, 2, 2));
    }

    @Test
    void wrongChoiceRequiresARealRetryAndMissedDeadlineCannotWin() {
        assertTrue(haul.join(helper, 1));
        assertTrue(haul.start(host, 2));
        int correct = haul.target(host);
        assertEquals(RETRY, haul.move(host, haul.token, 1, 1 - correct, 3));
        assertEquals(WAIT, haul.move(host, haul.token, 1, correct, 4));
        assertEquals(READY, haul.move(host, haul.token, 1, correct, 1600));
        assertEquals(STALE, haul.move(helper, haul.token, 1, haul.target(helper), 15002));
    }

    @Test
    void expiredOfferCannotBeReopened() {
        assertTrue(haul.join(helper, 29999));
        assertFalse(haul.start(host, 30000));
        assertFalse(haul.join(UUID.randomUUID(), 30000));
    }

    @Test
    void oldLobbyAndRoundControlsCannotCancelTheNextStage() {
        String ticket = haul.token;
        assertTrue(haul.current(ticket, 0, 0));
        assertFalse(haul.current("previous", 0, 0));
        assertTrue(haul.join(helper, 3));
        assertTrue(haul.start(host, 4));
        assertFalse(haul.current(ticket, 0, 5));
        assertTrue(haul.current(ticket, 1, 5));
        assertEquals(READY, haul.move(helper, ticket, 1, haul.target(helper), 6));
        assertEquals(NEXT, haul.move(host, ticket, 1, haul.target(host), 7));
        assertFalse(haul.current(ticket, 1, 8));
        assertTrue(haul.current(ticket, 2, 15006));
        assertFalse(haul.current(ticket, 2, 15007));
    }
}
