package wiki.creeper.harbor.tools;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.*;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.GatheringDrops;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.economy.content.RecipeDef;
import wiki.creeper.harbor.economy.content.ShopDef;
import wiki.creeper.harbor.economy.content.StationDef;
import wiki.creeper.harbor.economy.service.CraftMath;
import wiki.creeper.harbor.fishing.content.FoodBuffs;
import wiki.creeper.harbor.fishing.content.JunkTable;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.quest.content.*;
import wiki.creeper.harbor.quest.logic.*;

/**
 * Check the shipped catalog across module boundaries, using the real parser and quest engine rules.
 */
class HarborLifeTest {
    static ContentSnapshot data;

    @BeforeAll
    static void load() {
        data = HarborTools.loader().load(Path.of("../content")).orThrow();
    }

    private static QuestDef quest(String id) {
        return data.get(QuestDef.TYPE, HarborId.parse("quest/" + id)).orElseThrow();
    }

    private static RecipeDef recipe(String id) {
        return data.get(RecipeDef.TYPE, HarborId.parse("recipe/" + id)).orElseThrow();
    }

    @Test
    void harborBreakfastRequiresTheCatchBeforeCooking() {
        var q = quest("daily/inn_breakfast");
        var start = Progress.start(q.hash(), "day", Progress.Snapshot.NONE, 0);
        assertFalse(QuestMachine.add(q, start, "breakfast", 1).changed());
        var fish = data.get(FishDef.TYPE, HarborId.parse("fish/harbor_mackerel")).orElseThrow();
        var target = q.objective("mackerel").orElseThrow();
        assertTrue(
                Matchers.matchesFish(
                        target,
                        CatchFacts.fish(fish.id(), fish.grade(), fish.region(), 1, 30, false)));
        assertFalse(
                Matchers.matchesFish(
                        target,
                        CatchFacts.fish(fish.id(), fish.grade(), fish.region(), 1, 30, true)));
        var caught = QuestMachine.add(q, start, "mackerel", 1).progress();
        var meal = recipe("salt_mackerel");
        assertTrue(
                ((RecipeDef.FishMatch) meal.ingredients().getFirst())
                        .fishAny()
                        .contains(fish.id()));
        var goal = QuestMachine.current(q, caught).getFirst();
        assertEquals("cook", goal.type());
        assertFalse(Matchers.matchesId(goal, recipe("grilled_fish").result().id()));
        assertTrue(Matchers.matchesId(goal, meal.result().id()));
        var done = QuestMachine.add(q, caught, goal.key(), 1).progress();
        assertTrue(QuestMachine.ready(q, done));
        assertFalse(QuestMachine.add(q, done, goal.key(), 1).changed());
    }

    @Test
    void weeklyUsesPlatesAndNeedsAnActualMeal() {
        var q = quest("weekly/harbor_table");
        var progress = Progress.start(q.hash(), "week", Progress.Snapshot.NONE, 0);
        progress = QuestMachine.add(q, progress, "cook", 5).progress();
        assertEquals(5, progress.count("cook"));
        progress = QuestMachine.add(q, progress, "gather", 12).progress();
        progress = QuestMachine.add(q, progress, "catch", 25).progress();
        progress = QuestMachine.add(q, progress, "cook", 3).progress();
        assertEquals(6, progress.count("cook"));
        assertFalse(QuestMachine.ready(q, progress));
        assertTrue(QuestMachine.ready(q, QuestMachine.add(q, progress, "dinner", 1).progress()));
    }

    @Test
    void objectivesUseTheRightTargetKinds() {
        assertTrue(LifeObjective.accepts("cook", Target.id(HarborId.parse("item/food/clam_soup"))));
        assertFalse(
                LifeObjective.accepts("craft", Target.id(HarborId.parse("item/food/clam_soup"))));
        assertFalse(LifeObjective.accepts("cook", Target.id(HarborId.parse("item/material/clam"))));
        assertTrue(LifeObjective.accepts("gather", Target.id(HarborId.parse("minecraft:potato"))));
        assertFalse(LifeObjective.accepts("gather", Target.id(HarborId.parse("minecraft:stone"))));
        assertFalse(
                LifeObjective.accepts("sell", Target.id(HarborId.parse("fish/harbor_mackerel"))));
        for (String type : LifeObjective.TYPES) {
            assertTrue(data.single(AchievementDef.TYPE).byType().containsKey(type), type);
        }
    }

    @Test
    void targetListsRespectActualSourcesAndDailyRotation() {
        var scale = HarborId.parse("item/material/boss_scale");
        assertFalse(LifeObjective.available(data, "gather").test(scale));
        assertFalse(LifeObjective.available(data, "craft").test(scale));
        assertTrue(
                LifeObjective.available(data, "gather").test(HarborId.parse("item/material/clam")));
        assertTrue(
                LifeObjective.available(data, "craft").test(recipe("glow_ink_sac").result().id()));
        assertTrue(LifeObjective.available(data, "cook").test(recipe("clam_soup").result().id()));
        assertFalse(
                LifeObjective.available(data, "inn_order").test(recipe("clam_soup").result().id()));
        assertTrue(
                LifeObjective.available(data, "inn_order")
                        .test(recipe("grilled_fish").result().id()));
        var objectives =
                data.single(AchievementDef.TYPE).achievements().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        AchievementDef.Achievement::id,
                                        AchievementDef.Achievement::objective));
        var clam = objectives.get("life_clam");
        assertTrue(Matchers.matchesRaw(clam, "item/material/clam"));
        assertFalse(Matchers.matchesRaw(clam, "item/material/berry"));
        assertTrue(Matchers.matchesRaw(objectives.get("life_pair"), "any"));
    }

    @Test
    void squidProcessingSuppliesAllInkRecipes() {
        var ink = recipe("glow_ink_sac");
        assertEquals(RecipeDef.Station.WORKSHOP, ink.station());
        assertEquals(RecipeDef.Unlock.NONE, ink.unlock());
        assertTrue(
                ((RecipeDef.FishMatch) ink.ingredients().getFirst())
                        .fishAny()
                        .contains(FishId.parse("fish/little_squid")));
        for (String name : List.of("glow_bait", "glow_float", "fish_finder")) {
            assertTrue(
                    recipe(name).ingredients().stream()
                            .anyMatch(
                                    i ->
                                            i instanceof RecipeDef.Item in
                                                    && in.item().equals(ink.result())));
        }
    }

    @Test
    void allDishesHaveSourceAndEffectsAndNoSecretBypass() {
        var meals =
                data.all(RecipeDef.TYPE).values().stream()
                        .filter(r -> r.station() == RecipeDef.Station.COOKING)
                        .toList();
        Set<ItemId> outputs = new HashSet<>();
        var buffs = data.single(FoodBuffs.TYPE);
        var balance = data.single(Balance.TYPE);
        for (var meal : meals) {
            assertTrue(outputs.add(meal.result()));
            assertEquals(1, meal.amount());
            assertEquals(
                    ItemDef.Type.FOOD,
                    data.get(ItemDef.TYPE, meal.result().id()).orElseThrow().type());
            String path = "kitchen.recipes." + meal.id().name() + ".";
            assertTrue(
                    Set.of("boil", "grill", "cut", "fry", "brew", "smoke")
                            .contains(balance.string(path + "method").orElseThrow()));
            assertTrue(balance.integer(path + "level", 0) > 0);
            assertTrue(balance.string(path + "effect").isPresent());
            if (!meal.result().equals(ItemId.parse("item/food/grilled_fish")))
                assertTrue(buffs.of(meal.result()).isPresent(), meal.id().toString());
        }
        assertEquals(45, outputs.size());
        assertEquals(14, meals.stream().filter(r -> r.orderable(balance)).count());
        for (String vegetable : List.of("onion", "cabbage", "tomato")) {
            var id = ItemId.parse(GatheringDrops.target(vegetable));
            var dishes =
                    meals.stream()
                            .filter(
                                    r ->
                                            r.ingredients().stream()
                                                    .anyMatch(
                                                            i ->
                                                                    i instanceof RecipeDef.Item item
                                                                            && item.item()
                                                                                    .equals(id)))
                            .toList();
            assertEquals(3, dishes.size());
            assertTrue(dishes.stream().noneMatch(r -> r.orderable(balance)));
        }
        assertTrue(outputs.containsAll(buffs.buffs().keySet()));
        assertTrue(recipe("clam_soup").unlock().flags().contains("gather/clam_soup"));
        assertEquals(
                data.all(ItemDef.TYPE).values().stream()
                        .filter(i -> i.type() == ItemDef.Type.FOOD)
                        .count(),
                outputs.size());
    }

    @Test
    void newMealsAcceptEveryAlternativeAndRequireEveryIngredient() {
        for (var name : GatheringDrops.VEGETABLES) {
            assertFalse(
                    LifeObjective.available(data, "gather")
                            .test(HarborId.parse(GatheringDrops.target(name))));
        }
        for (var key :
                List.of(
                        "harbor_jerky",
                        "stuffed_fish_potato",
                        "bay_roll",
                        "berry_chill",
                        "river_mushroom",
                        "tidal_salad",
                        "coral_kebab",
                        "fjord_braise",
                        "dawn_grill",
                        "trench_hotpot",
                        "bori_feast")) {
            var meal = recipe(key);
            assertFalse(meal.orderable(data.single(Balance.TYPE)));
            var needs = CraftMath.needs(meal, 0, 0);
            int options =
                    meal.ingredients().stream()
                            .filter(RecipeDef.FishMatch.class::isInstance)
                            .map(RecipeDef.FishMatch.class::cast)
                            .mapToInt(m -> m.fishAny().size())
                            .max()
                            .orElse(1);
            assertTrue(options > 0);
            for (int option = 0; option < options; option++) {
                var slots = new ArrayList<CraftMath.Slot>();
                for (var ingredient : meal.ingredients()) {
                    int i = slots.size();
                    assertEquals(1, ingredient.count());
                    switch (ingredient) {
                        case RecipeDef.Item item ->
                                slots.add(
                                        new CraftMath.Slot(
                                                i, new HarborItem.Plain(item.item(), 1), null, 1));
                        case RecipeDef.Vanilla van ->
                                slots.add(new CraftMath.Slot(i, null, van.key(), 1));
                        case RecipeDef.FishMatch fish -> {
                            var sample =
                                    new HarborItem.Fish(
                                            fish.fishAny().get(option),
                                            12.3,
                                            Quality.of(2),
                                            new PlayerRef(UUID.randomUUID(), "tester"),
                                            new SeasonId(1),
                                            java.time.Instant.EPOCH,
                                            null,
                                            1);
                            assertTrue(
                                    CraftMath.usable(
                                            sample, id -> data.get(FishDef.TYPE, id.id())));
                            slots.add(new CraftMath.Slot(i, sample, null, 1));
                        }
                    }
                }
                var plan =
                        CraftMath.allocate(needs, slots, id -> data.get(FishDef.TYPE, id.id()))
                                .orElseThrow();
                assertEquals(slots.size(), plan.size());
                for (int i = 0; i < slots.size(); i++) {
                    var partial = new ArrayList<>(slots);
                    partial.remove(i);
                    assertTrue(
                            CraftMath.allocate(
                                            needs, partial, id -> data.get(FishDef.TYPE, id.id()))
                                    .isEmpty());
                }
            }
        }
    }

    @Test
    void everyIngredientAndUnlockHasAnUpstreamSource() {
        Set<String> available = new HashSet<>();
        data.all(ShopDef.TYPE)
                .values()
                .forEach(shop -> shop.entries().forEach(e -> available.add(e.key())));
        if (available.contains("vanilla/minecraft:glass_bottle"))
            available.add("vanilla/minecraft:potion");
        data.single(JunkTable.TYPE)
                .regions()
                .values()
                .forEach(table -> table.forEach(d -> available.add(d.item().id().path())));
        data.all(BossDef.TYPE).values().stream()
                .filter(b -> !b.story())
                .flatMap(b -> b.loot().drops().stream())
                .filter(d -> d.chance() > 0)
                .forEach(d -> available.add(d.item().id().path()));
        Set<String> islandDrops = new HashSet<>();
        for (var theme : wiki.creeper.harbor.world.api.IsletTheme.values()) {
            for (String key : List.of(theme.first, theme.second, theme.catchId)) {
                String path = "item/islet/" + key;
                assertTrue(islandDrops.add(path), path);
                assertTrue(data.get(ItemDef.TYPE, HarborId.parse(path)).isPresent(), path);
            }
        }
        assertEquals(24, islandDrops.size());
        available.addAll(islandDrops);
        for (String material : GatheringDrops.MATERIALS)
            available.add(GatheringDrops.target(material));
        for (String id : GatheringDrops.VANILLA) available.add("vanilla/" + id);
        var recipes = data.all(RecipeDef.TYPE).values();
        Set<String> skills = new HashSet<>();
        data.all(SkillNode.TYPE)
                .values()
                .forEach(n -> n.effects().forEach(effect -> skills.add(effect.stat().key())));
        assertTrue(
                skills.containsAll(
                        Set.of("anchor_tension_limit", "feast_share", "food_buff_duration")));
        for (var recipe : recipes) {
            assertTrue(
                    data.all(StationDef.TYPE).values().stream()
                            .anyMatch(
                                    s ->
                                            s.kind()
                                                    .craftStation()
                                                    .filter(recipe.station()::equals)
                                                    .isPresent()));
            if (recipe.unlock().feature() != null)
                assertTrue(skills.contains(recipe.unlock().feature()));
        }
        boolean added;
        do {
            added = false;
            for (var r : recipes) {
                if (r.ingredients().stream().allMatch(i -> reachable(i, available)))
                    added |= available.add(r.result().id().path());
            }
        } while (added);
        for (var r : recipes)
            for (var i : r.ingredients())
                assertTrue(reachable(i, available), r.id() + " requires " + i);
    }

    private static boolean reachable(RecipeDef.Ingredient ingredient, Set<String> available) {
        return switch (ingredient) {
            case RecipeDef.Item i -> available.contains(i.item().id().path());
            case RecipeDef.Vanilla v -> available.contains("vanilla/" + v.key());
            case RecipeDef.FishMatch m ->
                    data.all(FishDef.TYPE).values().stream()
                            .anyMatch(
                                    f ->
                                            !f.releaseOnly()
                                                    && !f.grade().isAtLeast(Grade.LEGENDARY)
                                                    && (m.fishAny().isEmpty()
                                                            || m.fishAny().contains(f.id()))
                                                    && (m.region() == null
                                                            || m.region().equals(f.region()))
                                                    && (m.gradeMin() == null
                                                            || f.grade().isAtLeast(m.gradeMin())));
        };
    }
}
