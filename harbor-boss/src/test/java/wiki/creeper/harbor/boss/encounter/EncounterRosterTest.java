package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossRole;

class EncounterRosterTest {
    @Test
    void summonNeedsTheMinimumCrewAtDepartureAndAfterReconnect() {
        for (int min : List.of(2, 4)) {
            var crew =
                    IntStream.range(0, min)
                            .mapToObj(
                                    i -> new Member(new UUID(0, i), "crew", BossRole.ANCHOR, true))
                            .toList();
            UUID leader = crew.getFirst().uuid;
            assertTrue(EncounterRoster.enoughCrew(crew, leader, min, ignored -> true));
            Member last = crew.getLast();
            last.absentSince = 100;
            assertFalse(EncounterRoster.enoughCrew(crew, leader, min, ignored -> true));
            last.absentSince = -1;
            assertTrue(EncounterRoster.enoughCrew(crew, leader, min, ignored -> true));
            assertFalse(EncounterRoster.enoughCrew(crew, leader, min, id -> !id.equals(last.uuid)));
        }
    }

    @Test
    void noAbsentPlayerIsPulledBackByTheIntroCamera() {
        Member leader = new Member(new UUID(0, 1), "leader", BossRole.CAPTAIN, true);
        Member a = new Member(new UUID(0, 2), "a", BossRole.ANCHOR, true);
        Member b = new Member(new UUID(0, 3), "b", BossRole.ANCHOR, true);
        List<Member> crew = List.of(leader, a, b);
        assertFalse(
                EncounterRoster.enoughCrew(crew, leader.uuid, 2, id -> !id.equals(leader.uuid)));
        assertFalse(EncounterRoster.enoughCrew(crew, leader.uuid, 2, id -> !id.equals(a.uuid)));
        assertTrue(EncounterRoster.enoughCrew(crew, leader.uuid, 2, ignored -> true));
    }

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
