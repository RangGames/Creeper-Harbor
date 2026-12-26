package wiki.creeper.harbor.boss.party;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.party.ReadyCheck.Result;

class ReadyCheckTest {
    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    private final ReadyCheck check = new ReadyCheck(List.of(a, b), 30);

    @Test
    void approvalNeedsDistinctMembersAndCannotReplay() {
        assertEquals(Result.IGNORED, check.answer(UUID.randomUUID(), true, 1));
        assertEquals(Result.WAITING, check.answer(b, true, 2));
        assertEquals(Result.IGNORED, check.answer(b, false, 3));
        assertEquals(1, check.count());
        assertEquals(Result.APPROVED, check.answer(a, true, 4));
        assertEquals(Result.IGNORED, check.answer(a, true, 5));
    }

    @Test
    void declineIsFinal() {
        assertEquals(Result.DECLINED, check.answer(a, false, 2));
        assertEquals(Result.IGNORED, check.answer(b, true, 3));
    }

    @Test
    void deadlineIsExclusiveEvenWhenServerTicksAreLate() {
        assertEquals(Result.WAITING, check.answer(a, true, 29));
        assertEquals(Result.EXPIRED, check.answer(b, true, 30));
        assertEquals(Result.IGNORED, check.answer(b, true, 35));
    }

    @Test
    void rejectsMissingAndDuplicateMembers() {
        assertThrows(IllegalArgumentException.class, () -> new ReadyCheck(List.of(a, a), 30));
        assertThrows(IllegalArgumentException.class, () -> new ReadyCheck(List.of(), 30));
    }
}
