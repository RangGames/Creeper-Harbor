package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossRole;

class EncounterRosterTest {
    @Test
    void roleSelectionCannotSkipLeaderDifficultyEvenOnReconnect() {
        Member leader = new Member(UUID.randomUUID(), "leader", BossRole.CAPTAIN, true);
        Member crew = new Member(UUID.randomUUID(), "crew", BossRole.ANCHOR, true);
        List<Member> party = List.of(leader, crew);
        assertFalse(EncounterRoster.ready(party));
        crew.chose = true;
        leader.chose = true;
        leader.choosingDifficulty = true;
        assertFalse(EncounterRoster.ready(party));
        leader.absentSince = 50;
        assertFalse(EncounterRoster.ready(party));
        leader.absentSince = -1;
        leader.choosingDifficulty = false;
        leader.difficultyChosen = true;
        assertTrue(EncounterRoster.ready(party));
        crew.absentSince = 60;
        leader.absentSince = 60;
        assertFalse(EncounterRoster.ready(party));
    }

    @Test
    void unavailableMembersCannotKeepActing() {
        Member crew = new Member(UUID.randomUUID(), "crew", BossRole.ANCHOR, true);
        assertTrue(crew.canAct(0));
        crew.fallenUntil = 100;
        assertFalse(crew.canAct(99));
        assertTrue(crew.canAct(100));
        crew.awaitingRespawn = true;
        assertFalse(crew.canAct(101));
        crew.awaitingRespawn = false;
        crew.absentSince = 102;
        assertFalse(crew.canAct(102));
        crew.absentSince = -1;
        assertTrue(crew.canAct(103));
        crew.dropped = true;
        assertFalse(crew.canAct(104));
    }
}
