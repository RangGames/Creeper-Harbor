package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AuctionLoreTest {
    @Test
    void allowsOnlyKnownPublicStatsAndParts() {
        var parts = Set.of("찌: 산호 찌");
        for (String s : List.of("찌: 산호 찌", "항구 제련 +2", "감는 속도 +5%", "단단한 매듭 III"))
            assertTrue(AuctionLore.publicStat(s, parts));
        for (String s :
                List.of(
                        "낚은 사람 Test",
                        "찌: Test",
                        "감는 속도 +5% Test",
                        "2027-01-01",
                        "아이디",
                        "/tell Test")) assertFalse(AuctionLore.publicStat(s, parts));
    }

    @Test
    void stripsFormattingAndLimitsPublicDescriptions() {
        var result =
                AuctionLore.finish(
                        List.of("품질 ★3"), List.of("<gold>설명</gold>", "설명", "🐟".repeat(161)));
        assertEquals(List.of("품질 ★3", "설명", "🐟".repeat(160)), result);
        assertEquals(
                24,
                AuctionLore.finish(
                                List.of(),
                                java.util.stream.IntStream.range(0, 30)
                                        .mapToObj(Integer::toString)
                                        .toList())
                        .size());
    }
}
