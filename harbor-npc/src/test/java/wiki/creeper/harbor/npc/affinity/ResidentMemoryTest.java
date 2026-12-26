package wiki.creeper.harbor.npc.affinity;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.logic.AffinityMath;

class ResidentMemoryTest {
    private static final NpcId HANSOL = NpcId.parse("npc/hansol");
    private static final NpcId BAWI = NpcId.parse("npc/bawi");
    private static final HarborId FISH = HarborId.parse("fish/lighthouse_hairtail");
    private static final HarborId FOOD = HarborId.parse("item/food/snapper_slices");
    private static final HarborId PUFFER = HarborId.parse("fish/gunpowder_pufferfish");
    private static final Map<HarborId, Integer> GIFTS = Map.of(FISH, 15, FOOD, 15, PUFFER, -5);
    private final Flags persisted = new Flags();
    private final UUID user = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();

    private ResidentMemory login() {
        return new ResidentMemory(persisted, LoggerFactory.getLogger(ResidentMemoryTest.class));
    }

    private DiscoveredTastes row(
            ResidentMemory memory, UUID player, NpcId npc, GiftReaction group) {
        return DiscoveredTastes.of(
                GIFTS,
                group,
                score -> AffinityMath.reaction(score, 15, 5),
                item -> memory.knows(player, npc, item),
                item -> {
                    assertTrue(
                            memory.knows(player, npc, item),
                            "A hidden name must not even be resolved");
                    return item.equals(FISH) ? "등대 갈치" : item.equals(FOOD) ? "참돔회" : "화약 복어";
                });
    }

    @Test
    void oneGiftRevealsOnlyOneItemForThatPersonEvenAfterRelogAndSeasonChange() {
        var memory = login();
        assertEquals(
                "아직 모름", row(memory, user, HANSOL, GiftReaction.LOVE).text("아직 모름", "???", " · "));
        memory.discover(user, HANSOL, FISH);
        memory.discover(user, HANSOL, FISH);
        assertEquals(1, persisted.writes);
        var rejoined = login();
        assertEquals(
                "등대 갈치 · ???",
                row(rejoined, user, HANSOL, GiftReaction.LOVE).text("아직 모름", "???", " · "));
        assertTrue(row(rejoined, user, BAWI, GiftReaction.LOVE).names().isEmpty());
        assertTrue(row(rejoined, stranger, HANSOL, GiftReaction.LOVE).names().isEmpty());
        assertTrue(row(rejoined, user, HANSOL, GiftReaction.DISLIKE).names().isEmpty());
        rejoined.discover(user, HANSOL, FOOD);
        rejoined.discover(user, HANSOL, PUFFER);
        assertEquals(List.of("화약 복어"), row(rejoined, user, HANSOL, GiftReaction.DISLIKE).names());
        assertEquals(
                "등대 갈치 · 참돔회",
                row(rejoined, user, HANSOL, GiftReaction.LOVE).text("아직 모름", "???", " · "));
    }

    @Test
    void onlyTheFirstAnswerIsRememberedAndReplaysDoNotUnlockUnreadChapters() {
        var memory = login();
        assertEquals(List.of(), ResidentStories.available(0, n -> false));
        assertEquals(List.of(1), ResidentStories.available(4, n -> false));
        memory.answer(user, HANSOL, 1, "b");
        memory.answer(user, HANSOL, 1, "a");
        var relog = login();
        assertEquals(Optional.of("b"), relog.choice(user, HANSOL, 1));
        assertTrue(relog.choice(user, BAWI, 1).isEmpty());
        assertTrue(relog.choice(stranger, HANSOL, 1).isEmpty());
        assertTrue(relog.choice(user, HANSOL, 2).isEmpty());
        assertEquals(
                List.of(2, 1),
                ResidentStories.available(4, n -> relog.choice(user, HANSOL, n).isPresent()));
        assertEquals(
                List.of(1),
                ResidentStories.available(0, n -> relog.choice(user, HANSOL, n).isPresent()));
        assertEquals(List.of(4, 3, 2, 1), ResidentStories.available(4, n -> true));
        assertEquals(1, persisted.writes);
    }

    @Test
    void inventoryCannotRankHiddenTastesAndNeverOffersReservedUnits() {
        int unknown = GiftMenu.sortTier(Optional.empty());
        assertEquals(unknown, GiftMenu.sortTier(Optional.of(GiftReaction.NORMAL)));
        assertTrue(GiftMenu.sortTier(Optional.of(GiftReaction.LOVE)) < unknown);
        assertTrue(GiftMenu.sortTier(Optional.of(GiftReaction.DISLIKE)) > unknown);
        assertFalse(GiftPolicy.spare(0, 0));
        assertFalse(GiftPolicy.spare(1, 1));
        assertFalse(GiftPolicy.spare(5, 7));
        assertTrue(GiftPolicy.spare(6, 5));
    }

    @Test
    void keysFitTheFlagTableAndKeepNamespacesSeparate() {
        String direct = ResidentMemory.giftKey(HANSOL, FISH);
        assertEquals("npc_gift/hansol/fish/lighthouse_hairtail", direct);
        assertNotEquals(
                direct,
                ResidentMemory.giftKey(HANSOL, HarborId.parse("custom:fish/lighthouse_hairtail")));
        var longNpc = NpcId.parse("npc/" + "long".repeat(30));
        var longGift = ResidentMemory.giftKey(longNpc, FISH);
        assertTrue(longGift.length() <= 96);
        assertEquals(longGift, FlagService.requireName(longGift));
        assertNotEquals(longGift, ResidentMemory.storyKey(longNpc, 1));
        assertNotEquals(longGift, ResidentMemory.giftKey(longNpc, FOOD));
    }

    private static final class Flags implements FlagService {
        final Map<UUID, Map<String, String>> permanent = new HashMap<>();
        int writes;

        @Override
        public boolean hasPlayer(UUID player, String key) {
            return playerValue(player, key).isPresent();
        }

        @Override
        public Optional<String> playerValue(UUID player, String key) {
            return Optional.ofNullable(permanent.getOrDefault(player, Map.of()).get(key));
        }

        @Override
        public CompletableFuture<Void> setPlayer(
                UUID player, Scope scope, String key, String value) {
            assertEquals(Scope.PERM, scope);
            assertTrue(key.length() <= 96);
            writes++;
            permanent
                    .computeIfAbsent(player, id -> new HashMap<>())
                    .put(FlagService.requireName(key), value);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> unsetPlayer(UUID owner, String key) {
            throw new AssertionError();
        }

        @Override
        public boolean hasServer(String key) {
            throw new AssertionError();
        }

        @Override
        public Optional<String> serverValue(String key) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> setServer(String key, String value, boolean seasonal) {
            throw new AssertionError();
        }

        @Override
        public CompletableFuture<Void> unsetServer(String key) {
            throw new AssertionError();
        }
    }
}
