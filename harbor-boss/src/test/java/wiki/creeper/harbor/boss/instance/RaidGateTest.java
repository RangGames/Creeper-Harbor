package wiki.creeper.harbor.boss.instance;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.content.type.Balance;

class RaidGateTest {
    private static final Balance RULES =
            Balance.of(
                    Map.of(
                            "boss.instance.min_week",
                            "4",
                            "boss.instance.min_level",
                            "50",
                            "quest.preview_start_day",
                            "20000"));

    @Test
    void checkCurrentSeasonLevelWeekAndLegacyCompletionOnBothServers() {
        var day = LocalDate.ofEpochDay(21000);
        assertFalse(RaidGate.from(RULES, 1, 3, day).eligible(50, true, true));
        var gate = RaidGate.from(RULES, 1, 4, day);
        assertFalse(gate.eligible(49, true, true));
        assertFalse(gate.eligible(70, false, false));
        assertTrue(gate.eligible(50, true, false));
        assertTrue(gate.eligible(50, false, true));
    }

    @Test
    void preseasonCalendarAppliesOnlyToFirstSeasonWeekZero() {
        var first = LocalDate.ofEpochDay(20000);
        assertFalse(RaidGate.from(RULES, 1, 0, first.plusDays(20)).eligible(50, true, true));
        assertTrue(RaidGate.from(RULES, 1, 0, first.plusDays(21)).eligible(50, true, true));
        assertFalse(RaidGate.from(RULES, 2, 0, first.plusDays(21)).eligible(50, true, true));
    }

    @Test
    void arrivalDeadlineCannotPromoteAnUndersizedOrDuplicatedParty() {
        var party = IntStream.range(0, 11).mapToObj(n -> new UUID(0, n)).toList();
        var size = new BossDef.PartyRule(6, 10, 8);
        assertFalse(RaidGate.fits(size, party.subList(0, 1)));
        assertFalse(RaidGate.fits(size, party.subList(0, 5)));
        assertTrue(RaidGate.fits(size, party.subList(0, 6)));
        assertTrue(RaidGate.fits(size, party.subList(0, 10)));
        assertFalse(RaidGate.fits(size, party));
        var duplicate = new ArrayList<>(party.subList(0, 5));
        duplicate.add(party.getFirst());
        assertFalse(RaidGate.fits(size, duplicate));
    }
}
