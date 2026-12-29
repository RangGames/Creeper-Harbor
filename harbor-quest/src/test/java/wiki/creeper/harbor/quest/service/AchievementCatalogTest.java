package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.quest.content.AchievementDef;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.AchievementData;

class AchievementCatalogTest {
    private static AchievementIndex index;
    private static AchievementDef raw;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        index = AchievementIndex.from(snapshot);
        raw = snapshot.single(AchievementDef.TYPE);
        assertEquals(snapshot.all(FishDef.TYPE).keySet(), index.fish.keySet());
        assertTrue(index.quests.keySet().containsAll(snapshot.all(QuestDef.TYPE).keySet()));
    }

    @Test
    void catalogIsConnectedAndDoesNotReplaceExistingProgressKeys() {
        assertEquals(23, index.tabs.size());
        assertEquals(145, index.fish.size());
        assertEquals(936, index.quests.size());
        assertEquals(46, index.skills.size());
        assertEquals(13, index.groups.size());
        assertEquals(45, index.groups.get("all_menu").size());
        assertEquals(34, index.groups.get("all_tools").size());
        assertEquals(
                707,
                index.groups.entrySet().stream()
                        .filter(e -> e.getKey().startsWith("all_tales_"))
                        .mapToInt(e -> e.getValue().size())
                        .sum());
        assertTrue(
                index.groups.get("all_menu").containsAll(List.of("life_soup", "mudflat_kitchen")));
        assertTrue(index.groups.get("all_tools").contains("life_ink"));
        assertTrue(
                index.byId
                        .keySet()
                        .containsAll(
                                List.of(
                                        "first_catch",
                                        "story_ch8",
                                        "release_first",
                                        "fortune_first",
                                        "boss_trench_raid")));
        assertEquals(index.byId.size(), index.byTab.values().stream().mapToInt(List::size).sum());
        assertEquals(8, index.of("lobby_quest").size());
        assertEquals(832, index.of("network_quest").size());
        assertEquals(4, index.questTotals.size());
        assertEquals(
                49, index.activities.keySet().stream().filter(x -> x.startsWith("meet/")).count());
        assertEquals(
                20, index.activities.keySet().stream().filter(x -> x.startsWith("forge/")).count());
        assertEquals(
                11,
                index.of("flag").stream()
                        .filter(a -> a.objective().target().raw().startsWith("boss_clear/"))
                        .count());
        for (var group : index.of("set")) {
            var members = index.groups.get(group.id());
            assertEquals(group.objective().count(), Set.copyOf(members).size());
            assertTrue(index.byId.keySet().containsAll(members));
        }
    }

    @Test
    void everyNativeEntryHasValidJsonAndAnEarlierParentOnTheSameTab() {
        var json = new AdvancementJson(LoggerFactory.getLogger("test"), model -> true);
        Set<String> loaded = new HashSet<>();
        for (var tab : index.def.tabs()) {
            var display =
                    JsonParser.parseString(json.root(tab))
                            .getAsJsonObject()
                            .getAsJsonObject("display");
            assertFalse(display.get("show_toast").getAsBoolean());
            assertTrue(loaded.add(AdvancementJson.rootPath(tab.id())));
        }
        for (var a : index.def.achievements()) {
            var path = index.parent(a);
            assertTrue(loaded.contains(path), a.id());
            assertTrue(loaded.add(AdvancementJson.path(a.id())), a.id());
            String parent = a.parent();
            if (parent != null && index.byId.containsKey(parent))
                assertEquals(a.tab(), index.byId.get(parent).tab());
            var node = JsonParser.parseString(json.child(a, path)).getAsJsonObject();
            assertEquals("harbor:" + path, node.get("parent").getAsString());
            assertFalse(node.has("rewards"));
            assertEquals(
                    "minecraft:impossible",
                    node.getAsJsonObject("criteria")
                            .getAsJsonObject("done")
                            .get("trigger")
                            .getAsString());
            var display = node.getAsJsonObject("display");
            assertFalse(display.get("announce_to_chat").getAsBoolean());
            assertEquals(a.hidden(), display.get("hidden").getAsBoolean());
            assertEquals(!AdvancementJson.quiet(a), display.get("show_toast").getAsBoolean());
            assertEquals(a.icon(), display.getAsJsonObject("icon").get("id").getAsString());
        }
    }

    @Test
    void absentPackModelFallsBackToTheBaseIconWithoutChangingTheAchievement() {
        var a = index.byId.get("make_glow_bait");
        assertNotNull(a);
        assertNotNull(a.model());
        var served = new HashSet<String>();
        var json = new AdvancementJson(LoggerFactory.getLogger("test"), served::contains);
        String parent = index.parent(a);
        var fallback = JsonParser.parseString(json.child(a, parent)).getAsJsonObject();
        var icon = fallback.getAsJsonObject("display").getAsJsonObject("icon");
        assertEquals(a.icon(), icon.get("id").getAsString());
        assertFalse(icon.has("components"));

        served.add(a.model());
        var available = JsonParser.parseString(json.child(a, parent)).getAsJsonObject();
        var custom = available.getAsJsonObject("display").getAsJsonObject("icon");
        var components = custom.remove("components").getAsJsonObject();
        assertEquals(a.model(), components.get("minecraft:item_model").getAsString());
        assertEquals(fallback, available);
    }

    @Test
    void unpublishingASpeciesFiltersItsRowSearchAndParentWithoutLosingProgress() {
        var row =
                index.fish.values().stream()
                        .filter(
                                a ->
                                        !a.hidden()
                                                && index.fish.values().stream()
                                                        .anyMatch(
                                                                child ->
                                                                        a.id().equals(
                                                                                        child
                                                                                                .parent())))
                        .findFirst()
                        .orElseThrow();
        var child =
                index.fish.values().stream()
                        .filter(a -> row.id().equals(a.parent()))
                        .findFirst()
                        .orElseThrow();
        var published = new HashSet<>(index.fish.keySet());
        assertTrue(published.remove(row.objective().target().id()));
        var restricted = new AchievementIndex(raw, published);
        assertEquals(index.byId.size() - 1, restricted.byId.size());
        assertFalse(restricted.byId.containsKey(row.id()));
        assertFalse(restricted.byTab.get(row.tab()).contains(row));
        assertEquals(AdvancementJson.rootPath(child.tab()), restricted.parent(child));
        var previous = AchievementData.EMPTY.withDone(row.id(), 1);
        var history = new AchievementHistory(restricted, previous);
        assertTrue(history.finish().isDone(row.id()));
        assertTrue(AchievementSearch.parse("달성").find(restricted, previous.done()).isEmpty());
        assertEquals(List.of(row), AchievementSearch.parse("달성").find(index, previous.done()));
    }

    @Test
    void restoringOneEpisodeTwiceNeverAdvancesADistinctCollectionOrPaysRewards() {
        var group = index.groups.get("all_tales_harbor");
        assertEquals(100, group.size());
        var history = new AchievementHistory(index, AchievementData.EMPTY);
        for (int n = 0; n < 101; n++) history.mark(index.byId.get(group.getFirst()));
        assertFalse(history.finish().isDone("all_tales_harbor"));
        assertEquals(1, history.earned().size());
        for (var id : group) history.mark(index.byId.get(id));
        assertTrue(history.finish().isDone("all_tales_harbor"));
        assertEquals(101, history.earned().size());
        var second = new AchievementHistory(index, history.finish());
        for (var id : group) second.mark(index.byId.get(id));
        assertTrue(second.finish().isDone("all_tales_harbor"));
        assertTrue(second.earned().isEmpty());
    }

    @Test
    void restoringCommittedDigsIsIdempotentAndIndependentFromBarrelsAndTraps() {
        var old = AchievementData.EMPTY.withCount("dig_50", 1);
        var first = new AchievementHistory(index, old);
        first.treasure(2, 0);
        var data = first.finish();
        assertTrue(data.isDone("dig_1"));
        assertEquals(2, data.count("dig_10"));
        assertEquals(2, data.count("dig_50"));
        assertFalse(data.isDone("flotsam_1"));
        assertFalse(data.isDone("trap_1"));
        var more = new AchievementHistory(index, data);
        more.treasure(1, 5);
        var merged = more.finish();
        assertEquals(2, merged.count("dig_10"));
        assertTrue(merged.isDone("flotsam_1"));
        assertEquals(5, merged.count("flotsam_30"));
        var replay = new AchievementHistory(index, merged);
        replay.treasure(2, 5);
        assertEquals(merged, replay.finish());
        assertTrue(replay.earned().isEmpty());
        assertTrue(replay.counts().isEmpty());
    }

    @Test
    void onlyKnownClearsAndBestChartValuesAreMergedOnce() {
        var old = AchievementData.EMPTY.withCount("quests_50", 32).withDone("first_catch", 1);
        var history = new AchievementHistory(index, old);
        var board = index.groups.get("all_daily").getFirst();
        var id = index.byId.get(board).objective().target().id();
        assertNotNull(id);
        var done =
                Set.of(
                        id,
                        HarborId.parse("quest/region/reo_meet"),
                        HarborId.parse("quest/region/tale_harbor_001"));
        history.quests(done);
        history.charts(
                Map.of(HarborId.parse("region/harbor"), 74, HarborId.parse("region/swamp"), 95));
        var restored = history.finish();
        assertEquals(32, restored.count("quests_50"));
        assertTrue(restored.isDone("quests_10"));
        assertEquals(32, restored.count("quests_500"));
        assertEquals(1, restored.count("board_50"));
        assertTrue(
                restored.done()
                        .containsAll(
                                List.of(
                                        "first_catch",
                                        "board_first",
                                        board,
                                        "q_region_reo_meet",
                                        "q_region_tale_harbor_001",
                                        "coast_harbor_25",
                                        "coast_swamp_95",
                                        "chart_full")));
        assertFalse(restored.isDone("coast_harbor_75"));
        assertEquals(74, restored.count("coast_harbor_75"));
        assertFalse(history.earned().containsKey("first_catch"));
        var second = new AchievementHistory(index, restored);
        second.charts(Map.of(HarborId.parse("region/harbor"), 40));
        second.quests(done);
        assertSame(restored, second.finish());
        assertTrue(second.earned().isEmpty());
        assertTrue(second.counts().isEmpty());
    }

    @Test
    void overlappingThresholdsUseTheHighestVerifiedCountAndRespectCatchConditions() {
        var previous =
                AchievementData.EMPTY
                        .withDone("first_catch", 1)
                        .withCount("catch_100", 87)
                        .withCount("catch_1000", 87)
                        .withCount("catch_5000", 87)
                        .withCount("donate_50", 12);
        var first = new AchievementHistory(index, previous);
        var current = first.finish();
        assertTrue(current.isDone("rod_more_10"));
        assertTrue(current.isDone("rod_more_50"));
        assertEquals(87, current.count("rod_more_250"));
        assertEquals(87, current.count("rod_more_10000"));
        assertFalse(current.isDone("catch_100"));
        assertFalse(current.isDone("quality_5"));
        assertFalse(current.isDone("size_1"));
        assertEquals(0, current.count("rare_more_10"));
        assertEquals(0, current.count("local_harbor_50"));
        assertEquals(0, current.count("exhibit_swamp_25"));
        assertTrue(current.isDone("patron_10"));
        assertFalse(first.earned().keySet().stream().anyMatch(first.counts()::containsKey));
        assertSame(current, new AchievementHistory(index, current).finish());
    }

    @Test
    void searchKeepsEpisodeNumbersAndPageFiltersAndNeverLeaksHiddenDetails() {
        var search = AchievementSearch.parse(" 미달성  신발 한 짝  1  3쪽 ");
        var one = AchievementSearch.parse("신발 한 짝 1화").find(index, Set.of());
        assertEquals(1, one.size());
        assertEquals("q_region_tale_harbor_001", one.getFirst().id());
        assertEquals(10, AchievementSearch.parse("신발한짝").find(index, Set.of()).size());
        assertEquals("신발한짝1", search.term());
        assertEquals(3, search.page());
        assertEquals("/업적 미달성 신발 한 짝 1 4쪽", search.command(4));
        assertTrue(
                search.find(index, Set.of()).stream().anyMatch(a -> a.id().endsWith("harbor_001")));
        assertTrue(
                search.find(index, Set.of("q_region_tale_harbor_001")).stream()
                        .noneMatch(a -> a.id().equals("q_region_tale_harbor_001")));
        assertEquals(
                index.byTab.get("sea_harbor"),
                AchievementSearch.parse("잔잔한 만").find(index, Set.of()));
        String secret = index.names.get("release_first");
        assertTrue(AchievementSearch.parse(secret).find(index, Set.of()).isEmpty());
        assertEquals(
                1,
                AchievementSearch.parse("달성 " + secret)
                        .find(index, Set.of("release_first"))
                        .size());
        var all = AchievementSearch.parse("달성 2쪽").filtered(AchievementSearch.ALL);
        assertEquals(1, all.page());
        assertFalse(all.overview());
        assertEquals(index.def.achievements(), all.find(index, Set.of()));
        assertEquals("신발 한 짝 1", search.filtered(AchievementSearch.OWNED).keyword());
        assertTrue(
                AchievementSearch.parse(secret)
                        .filtered(AchievementSearch.ALL)
                        .find(index, Set.of())
                        .isEmpty());
        assertTrue(AchievementSearch.parse("2쪽").overview());
        assertTrue(AchievementSearch.parse("미달성").find(index, index.byId.keySet()).isEmpty());
    }
}
