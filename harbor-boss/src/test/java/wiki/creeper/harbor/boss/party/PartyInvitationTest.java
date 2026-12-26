package wiki.creeper.harbor.boss.party;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.core.api.PartyService.Result;

class PartyInvitationTest {
    private final UUID leader = UUID.randomUUID(),
            other = UUID.randomUUID(),
            target = UUID.randomUUID();
    private final Set<UUID> busy = new HashSet<>();
    private final PartyManager manager = new PartyManager(busy::contains);
    private final long now = System.currentTimeMillis();

    @Test
    void pendingCannotBeReplacedLocallyOrRemotely() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 60000));
        assertEquals(Result.INVITE_PENDING, manager.invite(other, target, now, 60000));
        assertTrue(manager.partyOf(other).isEmpty());
        manager.applyInvite(target, UUID.randomUUID(), other, now + 61000);
        assertEquals(leader, manager.inviter(target, now).orElseThrow());
        assertEquals(Result.OK, manager.join(target, now));
        assertEquals(manager.partyOf(leader), manager.partyOf(target));
    }

    @Test
    void busyAcceptanceCanBeRetriedBeforeExpiry() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 20));
        busy.add(target);
        assertEquals(Result.BUSY, manager.join(target, now + 1));
        busy.clear();
        assertEquals(Result.OK, manager.join(target, now + 19));
        assertEquals(Result.OK, manager.invite(leader, other, now + 19, 10));
        assertEquals(Result.NO_INVITE, manager.join(other, now + 29));
    }

    @Test
    void lateDeclineDoesNotCancelFreshInvite() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 50));
        assertEquals(-1, manager.decline(target, other));
        long stamp = manager.decline(target, leader);
        assertEquals(now + 50, stamp);
        assertEquals(Result.NO_INVITE, manager.join(target, now));
        assertEquals(Result.OK, manager.invite(leader, target, now + 10, 50));
        manager.declined(target, leader, stamp);
        assertEquals(Result.OK, manager.join(target, now + 11));
    }

    @Test
    void oldLeaderCannotAdmitNewMembers() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 60000));
        assertEquals(Result.OK, manager.invite(leader, other, now, 60000));
        assertEquals(Result.OK, manager.join(other, now));
        assertEquals(Result.OK, manager.promote(leader, other));
        assertEquals(Result.NO_INVITE, manager.join(target, now + 1));
        assertEquals(Result.OK, manager.invite(other, target, now + 2, 60000));
        assertEquals(Result.OK, manager.disband(other));
        assertEquals(Result.NO_INVITE, manager.join(target, now + 3));
    }

    @Test
    void activeMemberLocksRosterEvenWhenLeaderIsOutside() {
        UUID applicant = UUID.randomUUID();
        assertEquals(Result.OK, manager.invite(leader, target, now, 60000));
        assertEquals(Result.OK, manager.join(target, now));
        assertEquals(Result.OK, manager.invite(leader, other, now, 60000));
        assertEquals(Result.OK, manager.join(other, now));
        assertEquals(Result.OK, manager.invite(leader, applicant, now, 60000));
        var roster = manager.partyOf(leader);
        busy.add(target);
        assertTrue(manager.busy(target));
        assertFalse(manager.busy(leader));
        assertEquals(Result.BUSY, manager.join(applicant, now));
        assertEquals(Result.BUSY, manager.invite(leader, UUID.randomUUID(), now, 60000));
        assertEquals(Result.BUSY, manager.promote(leader, other));
        assertEquals(Result.BUSY, manager.role(leader, other, BossRole.CAPTAIN));
        assertEquals(Result.BUSY, manager.kick(leader, other));
        assertEquals(Result.BUSY, manager.leave(leader));
        assertEquals(Result.BUSY, manager.disband(leader));
        assertEquals(roster, manager.partyOf(other));
        busy.clear();
        assertEquals(Result.OK, manager.join(applicant, now + 1));
        assertEquals(Result.OK, manager.disband(leader));
    }

    @Test
    void replacementFromSameLeaderInvalidatesPreviousButton() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 1000));
        var original = manager.invitation(target, now).orElseThrow();
        assertEquals(Result.OK, manager.invite(leader, target, now + 1000, 1000));
        var replacement = manager.invitation(target, now + 1000).orElseThrow();
        assertNotEquals(original.token(), replacement.token());
        assertNotEquals(original, replacement);
    }

    @Test
    void fullRosterReleasesOtherApplicantsImmediately() {
        assertEquals(Result.OK, manager.invite(leader, target, now, 60000));
        for (int i = 1; i < PartyService.MAX_MEMBERS; i++) {
            UUID guest = UUID.randomUUID();
            assertEquals(Result.OK, manager.invite(leader, guest, now, 60000));
            assertEquals(Result.OK, manager.join(guest, now));
        }
        assertTrue(manager.inviter(target, now).isEmpty());
        assertEquals(Result.OK, manager.invite(other, target, now, 60000));
    }

    @Test
    void localServerSwitchCannotShortenTheNextNetworkAbsence() {
        var holds = new PartySync.Absences();
        var switchToInstance = holds.left(target);
        var unrelated = holds.left(other);
        var disconnectedInFight = holds.left(target);
        assertFalse(holds.current(target, switchToInstance));
        assertFalse(holds.finish(target, switchToInstance));
        assertTrue(holds.finish(other, unrelated));
        assertTrue(holds.current(target, disconnectedInFight));
        assertTrue(holds.finish(target, disconnectedInFight));
        assertFalse(holds.finish(target, disconnectedInFight));
    }

    @Test
    void stalePresenceResponseCannotDropAReconnectingMember() {
        var holds = new PartySync.Absences();
        var old = holds.left(target);
        assertTrue(holds.current(target, old));
        holds.joined(target);
        assertFalse(holds.current(target, old));
        var current = holds.left(target);
        assertFalse(holds.finish(target, old));
        assertTrue(holds.finish(target, current));
    }
}
