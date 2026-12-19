package wiki.creeper.harbor.boss.party;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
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
}
