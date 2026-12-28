package wiki.creeper.harbor.collection.display;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.collection.content.DisplayCaseRules;
import wiki.creeper.harbor.collection.display.DisplayCaseManager.PlotView;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.TankBounds;
import wiki.creeper.harbor.world.api.VisitPolicy;

class DockTankTest {
    private static final HarborId CORAL = HarborId.parse("cosmetic/aquarium_coral_theme");

    private static PlotView dock() {
        var view =
                new PlotView(
                        new PlotInfo(
                                1,
                                UUID.randomUUID(),
                                "owner",
                                0,
                                0,
                                32,
                                "dock",
                                VisitPolicy.PUBLIC,
                                0,
                                "homes",
                                0,
                                0,
                                31,
                                31,
                                8,
                                64,
                                8,
                                0,
                                Set.of(),
                                Set.of()));
        view.slotCount = 6;
        return view;
    }

    private static DisplaySlot fish(int slot, boolean themed) {
        return new DisplaySlot(
                slot, FishId.parse("fish/cod"), 12, 1, Instant.EPOCH, themed ? CORAL : null);
    }

    @Test
    void delayedClearCannotOverwriteNewFishOrTheme() {
        var view = dock();
        var queue = new PlotOperations(Runnable::run);
        var save = new CompletableFuture<DisplaySlot>();
        long revision = view.revision(0);
        var first = queue.submit(1, () -> save.thenAccept(row -> view.replace(0, row)));
        var second =
                queue.submit(
                        1, () -> CompletableFuture.completedFuture(view.revision(0) == revision));
        assertFalse(second.isDone());
        save.complete(fish(0, false));
        first.join();
        assertFalse(second.join());
        long beforeTheme = view.revision(0);
        view.replace(0, fish(0, true));
        assertNotEquals(beforeTheme, view.revision(0));
        long beforeClear = view.revision(0);
        assertEquals(fish(0, true), view.replace(0, null));
        assertNotEquals(beforeClear, view.revision(0));
        assertFalse(view.rows.containsKey(0));
        long empty = view.revision(0);
        view.replace(0, null);
        assertNotEquals(empty, view.revision(0));
        assertEquals(0, view.revision(1));
    }

    @Test
    void sharedThemeSurvivesEmptyFishSlots() {
        var view = dock();
        var rules =
                new DisplayCaseRules(
                        6,
                        Map.of(),
                        1,
                        120,
                        32,
                        5,
                        6,
                        0.25,
                        null,
                        new DisplayCaseRules.Theme(null, "minecraft:sand", null),
                        List.of(
                                new DisplayCaseRules.Theme(
                                        CORAL, "minecraft:brain_coral_block", null)));
        var shared =
                DisplayCaseManager.sharedThemes(
                        Map.of(2, CORAL, 3, CORAL, 5, CORAL), Map.of(2, 0, 3, 0), rules);
        assertEquals(Map.of(0, CORAL, 5, CORAL), shared);
        view.tankThemes.putAll(shared);
        view.replace(2, fish(2, false));
        view.replace(2, null);
        assertEquals(shared, view.tankThemes);
    }

    @Test
    void tankChoicesUseLocalRows() {
        assertEquals(13, DisplayCaseMenus.choicePosition(1, 0));
        assertEquals(11, DisplayCaseMenus.choicePosition(2, 0));
        assertEquals(15, DisplayCaseMenus.choicePosition(2, 1));
        assertEquals(20, DisplayCaseMenus.choicePosition(4, 2));
        assertEquals(24, DisplayCaseMenus.choicePosition(4, 3));
    }

    @Test
    void grandTankNeedsAllFourChunksEvenAcrossNegativeCoordinates() {
        var bounds = new TankBounds("homes", -1, 64, 15, 1, 65, 16);
        for (int x : List.of(-1, 0)) {
            for (int z : List.of(0, 1)) {
                assertFalse(DisplayCaseRenderer.loaded(bounds, (cx, cz) -> cx != x || cz != z));
            }
        }
        assertTrue(
                DisplayCaseRenderer.loaded(
                        bounds, (x, z) -> x >= -1 && x <= 0 && z >= 0 && z <= 1));
        assertTrue(
                DisplayCaseRenderer.loaded(
                        new TankBounds("homes", -16, 64, 15, -16, 64, 15),
                        (x, z) -> x == -1 && z == 0));
    }
}
