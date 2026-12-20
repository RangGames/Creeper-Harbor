package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.economy.content.RecipeDef;

class TastingBookTest {
    @Test
    void onlyDistinctPersonalMealsAndBothCoursesCount() {
        var map = new HashMap<String, CookOrder.History>();
        var book = new CookOrder.Book(map, 22);
        for (var key :
                List.of(
                        "salt_mackerel",
                        "abalone_broth",
                        "clam_soup",
                        "trout_roast",
                        "river_mushroom"))
            map.put("harbor:recipe/" + key, new CookOrder.History(4, 2));
        map.put("harbor:recipe/harbor_jerky", new CookOrder.History(0, 0));
        var pages = TastingBook.PAGES;
        assertEquals(1, pages.get(0).progress(book).count());
        assertEquals(1, pages.get(1).progress(book).count());
        assertEquals(new TastingBook.Progress(2, "", 2), pages.get(2).progress(book));
        map.put("harbor:recipe/harbor_jerky", new CookOrder.History(1, 3, "2026-12-20"));
        map.put("harbor:recipe/stuffed_fish_potato", new CookOrder.History(1, 5, "2026-12-21"));
        assertEquals(new TastingBook.Progress(2, "2026-12-20", 5), pages.get(0).progress(book));
        assertFalse(TastingBook.complete(book));
        map.put("harbor:recipe/bay_roll", new CookOrder.History(1, 1, "2026-12-23"));
        assertTrue(TastingBook.complete(book));
        assertEquals(new TastingBook.Progress(2, "2026-12-23", 2), pages.get(1).progress(book));
    }

    @Test
    void missingUsesTheSameNonOverlappingPlanAsCooking() {
        String key = "minecraft:potato";
        var one = new CraftMath.Need(new RecipeDef.Vanilla(key, 1), 1);
        var needs = List.of(one, one);
        var single = List.of(new CraftMath.Slot(3, null, key, 1));
        assertEquals(List.of(one), CraftMath.missing(needs, single, id -> Optional.empty()));
        assertTrue(CraftMath.allocate(needs, single, id -> Optional.empty()).isEmpty());
        var pair = List.of(new CraftMath.Slot(3, null, key, 2));
        assertTrue(CraftMath.missing(needs, pair, id -> Optional.empty()).isEmpty());
        assertEquals(
                Map.of(3, 2),
                CraftMath.allocate(needs, pair, id -> Optional.empty()).orElseThrow());
    }
}
