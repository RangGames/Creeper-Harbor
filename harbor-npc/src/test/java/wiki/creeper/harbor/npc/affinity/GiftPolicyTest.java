package wiki.creeper.harbor.npc.affinity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.npc.api.AffinityLevel;
import wiki.creeper.harbor.npc.api.GiftReaction;
import wiki.creeper.harbor.npc.api.ReputationTier;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.ResidentDef;
import wiki.creeper.harbor.npc.data.AffinityState;
import wiki.creeper.harbor.npc.data.NpcData;
import wiki.creeper.harbor.npc.logic.AffinityMath;
import wiki.creeper.harbor.npc.logic.DialogEval;
import wiki.creeper.harbor.npc.logic.ReputationMath;

class GiftPolicyTest {
    private static ContentSnapshot content;

    @BeforeAll
    static void load() {
        ContentLoader loader = new ContentLoader();
        loader.register(ItemDef.TYPE);
        loader.register(FishDef.TYPE);
        loader.register(ResidentDef.TYPE);
        loader.register(DialogDef.TYPE);
        content = loader.load(Path.of("..", "content")).orThrow();
    }

    @Test
    void sameFoodHasIndependentReactionsGiftCountsAndDayRollover() {
        var food = ItemId.parse("item/food/spicy_stew");
        var bawi = NpcId.parse("npc/bawi");
        var hermit = NpcId.parse("npc/hermit");
        var today = LocalDate.of(2026, 12, 27);
        var tomorrow = today.plusDays(1);
        var state = NpcData.empty(today);
        int[] expected = {17, 0};
        int index = 0;
        for (var npc : List.of(bawi, hermit)) {
            var preferences = content.get(ResidentDef.TYPE, npc.id()).orElseThrow().gifts();
            assertTrue(
                    GiftPolicy.allows(
                            new HarborItem.Plain(food, 1), content, preferences.keySet()));
            int base = preferences.get(food.id());
            assertEquals(
                    npc.equals(bawi) ? GiftReaction.LOVE : GiftReaction.DISLIKE,
                    AffinityMath.reaction(base, 15, 5));
            assertEquals(npc.equals(bawi) ? 15 : -5, AffinityMath.giftPoints(base, 0, 0.25));
            var before = AffinityState.EMPTY.greeted(today).withPoints(2);
            assertEquals(0, state.affinity(npc).giftsOn(today));
            state =
                    state.withAffinity(
                            npc,
                            before.gifted(today)
                                    .withPoints(AffinityMath.apply(before.points(), base)));
            assertEquals(expected[index++], state.affinity(npc).points());
        }
        for (var npc : List.of(bawi, hermit)) {
            assertEquals(1, state.affinity(npc).giftsOn(today));
            assertEquals(0, state.affinity(npc).giftsOn(tomorrow));
            assertFalse(state.affinity(npc).greetedOn(tomorrow));
        }
        assertEquals(17, state.affinity(bawi).points());
        assertEquals(0, state.affinity(hermit).points());
        assertFalse(GiftPolicy.spare(1, 1));
        assertTrue(GiftPolicy.spare(2, 1));
    }

    @Test
    void reputationChangesOnlyTheGatedDialogOptionsAtEachThreshold() {
        assertFalse(visible("hansol", "green_light", 299));
        assertTrue(visible("hansol", "green_light", 300));
        assertFalse(visible("iseul", "ritual", 999));
        assertTrue(visible("iseul", "ritual", 1000));
    }

    @Test
    void hermitStartsWithTheCorrectGreetingOnBothSidesOfFriendship() {
        var tree = content.get(DialogDef.TYPE, HarborId.parse("dialog/hermit")).orElseThrow();
        var levels =
                List.of(
                        new AffinityLevel(0, 0, "stranger", 0, List.of()),
                        new AffinityLevel(1, 100, "neighbor", 0, List.of()),
                        new AffinityLevel(2, 300, "friend", 3, List.of()));
        for (int points : List.of(299, 300)) {
            var level = AffinityMath.levelFor(points, levels);
            assertEquals(points == 299 ? 0 : 3, level.discountPercent());
            var selected =
                    DialogEval.entry(
                            tree,
                            ref ->
                                    ref.key().equals("affinity_min")
                                            && level.level() >= ref.args().integer("level", 0));
            assertEquals(points == 299 ? "greet" : "riddle", selected.orElseThrow());
            assertEquals("revealed", DialogEval.entry(tree, ref -> true).orElseThrow());
        }
    }

    private static boolean visible(String npc, String choice, int points) {
        var tiers =
                List.of(
                        new ReputationTier(1, 0, "outsider"),
                        new ReputationTier(2, 300, "neighbor"),
                        new ReputationTier(3, 1000, "regular"));
        int tier = ReputationMath.tierFor(points, tiers);
        var tree = content.get(DialogDef.TYPE, HarborId.parse("dialog/" + npc)).orElseThrow();
        return tree.nodes().values().stream()
                .flatMap(
                        node ->
                                DialogEval.visibleOptions(
                                        node,
                                        ref ->
                                                !ref.key().equals("rep_tier_min")
                                                        || tier >= ref.args().integer("value", 1))
                                        .stream())
                .anyMatch(item -> item.option().label().equals("npc.dialog.option." + choice));
    }

    @Test
    void equipmentIsProtectedEvenIfListed() {
        for (String name :
                new String[] {
                    "boat/rowboat",
                    "boat/harbor_trawler",
                    "boat/icebreaker",
                    "boat/ocean_explorer",
                    "boat/repair_kit",
                    "tool/sea_chart",
                    "gear/cold_coat",
                    "rod/apprentice_bamboo",
                    "rod/relic_harbor",
                    "tool/rake",
                    "tool/bugnet",
                    "line/cotton",
                    "reel/brass",
                    "float/feather",
                    "trap/wood"
                }) {
            ItemId id = ItemId.parse("item/" + name);
            assertTrue(content.get(ItemDef.TYPE, id.id()).isPresent(), name);
            assertFalse(
                    GiftPolicy.allows(new HarborItem.Plain(id, 1), content, Set.of(id.id())), name);
        }
    }

    @Test
    void giftsIncludeFoodMaterialsAndOnlyListedBait() {
        for (String name : new String[] {"item/food/grilled_fish", "item/material/herb"}) {
            assertTrue(
                    GiftPolicy.allows(
                            new HarborItem.Plain(ItemId.parse(name), 1), content, Set.of()));
        }
        ItemId worm = ItemId.parse("item/bait/earthworm");
        var bait = new HarborItem.Plain(worm, 1);
        assertFalse(GiftPolicy.allows(bait, content, Set.of()));
        assertTrue(GiftPolicy.allows(bait, content, Set.of(worm.id())));
    }

    @Test
    void onlyKnownFishAreAccepted() {
        assertTrue(GiftPolicy.allows(fish("fish/harbor_mackerel"), content, Set.of()));
        assertFalse(GiftPolicy.allows(fish("fish/unknown_species"), content, Set.of()));
    }

    private static HarborItem.Fish fish(String species) {
        return new HarborItem.Fish(
                FishId.parse(species),
                20,
                Quality.of(5),
                new PlayerRef(UUID.randomUUID(), "angler"),
                new SeasonId(1),
                Instant.EPOCH,
                UUID.randomUUID(),
                1);
    }

    @Test
    void unknownAndBoundItemsFailClosed(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("items"));
        Files.writeString(
                root.resolve("items/test.yml"),
                """
                - {id: item/material/bound, name: Bound, type: material, grade: common, base_item: minecraft:paper, model: 'harbor:test', tradeable: false, season_reset: true}
                """);
        ContentLoader loader = new ContentLoader();
        loader.register(ItemDef.TYPE);
        var snapshot = loader.load(root).orThrow();
        for (String name : new String[] {"item/material/bound", "item/material/unknown"}) {
            ItemId id = ItemId.parse(name);
            assertFalse(GiftPolicy.allows(new HarborItem.Plain(id, 1), snapshot, Set.of(id.id())));
        }
    }
}
