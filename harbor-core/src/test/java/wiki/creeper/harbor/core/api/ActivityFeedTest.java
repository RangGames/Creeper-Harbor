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

    @Test
    void preservesAmountsAndReleaseNames() {
        assertEquals(
                new ActivityFeed.Entry("골드", "꽃게 사냥", 1, 0, 0, 1250, 0),
                ActivityFeed.transientNotice("rpg.crab_gold", Component.text("꽃게 사냥 · +1,250 골드")));
        assertEquals(
                ActivityFeed.Entry.amount("평판", "항구", 5),
                ActivityFeed.transientNotice("npc.reputation.gained", Component.text("항구 평판 +5")));
        assertNull(
                ActivityFeed.transientNotice("npc.reputation.gained", Component.text("알 수 없는 평판")));
        assertEquals(
                ActivityFeed.Entry.amount("낚시", "해구의 군주 · 도감 기록 후 방류", 0),
                ActivityFeed.transientNotice(
                        "fishing.result.released",
                        Component.text("해구의 군주을(를) 도감에 기록하고 바다로 돌려보냈습니다.")));
    }
}
