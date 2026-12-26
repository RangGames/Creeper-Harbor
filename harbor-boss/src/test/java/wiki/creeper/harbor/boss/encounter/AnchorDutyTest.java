package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.encounter.AnchorDuty.Candidate;
import wiki.creeper.harbor.boss.encounter.AnchorDuty.Rod;

class AnchorDutyTest {
    private static Member member(BossRole role) {
        return new Member(UUID.randomUUID(), role.name(), role, true);
    }

    @Test
    void oneStoredRodCanCoverRaidWhenPresetAnchorArrivesWithoutOne() {
        Member unarmed = member(BossRole.ANCHOR);
        Member owner = member(BossRole.MECHANIC);
        unarmed.chose = true;
        owner.preset = true;
        var party = List.of(new Candidate(unarmed, Rod.NONE), new Candidate(owner, Rod.STORED));
        assertEquals(List.of(owner), AnchorDuty.lineup(party, 2));
        assertTrue(AnchorDuty.lineup(List.of(new Candidate(unarmed, Rod.NONE)), 1).isEmpty());
    }

    @Test
    void preservesVolunteersThenPrefersRaisedRodsAndOpenRoles() {
        Member volunteer = member(BossRole.ANCHOR);
        Member stored = member(BossRole.HARPOONER);
        Member chosen = member(BossRole.CAPTAIN);
        Member raised = member(BossRole.QUARTERMASTER);
        chosen.chose = true;
        var party =
                List.of(
                        new Candidate(stored, Rod.STORED),
                        new Candidate(chosen, Rod.HELD),
                        new Candidate(raised, Rod.HELD),
                        new Candidate(volunteer, Rod.STORED));
        assertEquals(List.of(volunteer), AnchorDuty.lineup(party, 1));
        assertEquals(List.of(volunteer, raised), AnchorDuty.lineup(party, 2));
        assertEquals(List.of(volunteer, raised, chosen), AnchorDuty.lineup(party, 3));
    }

    @Test
    void handoverRespectsAbsenceKnockdownsAndTemporaryToolSwitches() {
        Member anchor = member(BossRole.ANCHOR);
        Member ready = member(BossRole.MECHANIC);
        Member backup = member(BossRole.HARPOONER);
        var party =
                List.of(
                        new Candidate(anchor, Rod.STORED),
                        new Candidate(backup, Rod.STORED),
                        new Candidate(ready, Rod.HELD));
        ready.fallenUntil = 100;
        assertNull(AnchorDuty.substitute(party, 99, true));
        assertSame(backup, AnchorDuty.substitute(party, 99, false));
        assertSame(ready, AnchorDuty.substitute(party, 100, true));
        ready.absentSince = 101;
        assertSame(backup, AnchorDuty.substitute(party, 101, false));
        backup.dropped = true;
        assertNull(AnchorDuty.substitute(party, 101, false));
        ready.absentSince = -1;
        assertSame(ready, AnchorDuty.substitute(party, 102, false));
    }
}
