package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.Test;

class ActivityFeedTest {
    @Test
    void preservesHistoryAndActions() {
        for (String key :
                new String[] {
                    "quest.accepted",
                    "quest.ready",
                    "quest.completed",
                    "quest.achievement.done",
                    "economy.mail.arrived",
                    "receipt.mail",
                    "receipt.ground",
                    "economy.auction.sold",
                    "gather.warn",
                    "jobs.advance.done",
                    "npc.affinity.level_up",
                    "unknown"
                }) {
            assertNull(ActivityFeed.transientNotice(key, Component.text("기록")));
        }
        assertNull(
                ActivityFeed.transientNotice(
                        "economy.busy",
                        Component.text("확인").clickEvent(ClickEvent.runCommand("/help"))));
    }

    @Test
    void resolvesShopMaterialAndGatheringReceipt() {
        assertEquals("감자", ActivityFeed.label(Component.translatable("item.minecraft.potato")));
        assertEquals("", ActivityFeed.label(Component.translatable("item.example.unknown")));
        assertEquals(
                ActivityFeed.Entry.amount("채집", "양파", 1),
                ActivityFeed.transientNotice(
                        "gather.got", Component.text("양파 아이템을 1개 얻었습니다. (인벤토리)")));
        assertNull(ActivityFeed.transientNotice("gather.got", Component.text("가방이 가득 찼어요")));
    }
}
