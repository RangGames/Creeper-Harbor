package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.data.PendingReward;

class DungeonPrizeTest {
    @Test
    void summaryCountsItemsAcrossStacksAndFish() {
        var loot =
                List.of(
                        new PendingReward.Entry("item", "harbor:item/crystal", 2, null),
                        new PendingReward.Entry("fish", "harbor:fish/test", 1, null));
        assertEquals(3, prize(loot).itemCount());
        assertEquals(0, prize(List.of()).itemCount());
    }

    private static DungeonPayout.Prize prize(List<PendingReward.Entry> items) {
        var reward =
                new PendingReward(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "dungeon", items);
        return new DungeonPayout.Prize(reward, 100);
    }
}
