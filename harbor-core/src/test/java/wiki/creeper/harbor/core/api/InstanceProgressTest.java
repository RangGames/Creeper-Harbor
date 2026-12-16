package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.SeasonId;

class InstanceProgressTest {
    private static final SeasonId SEASON = new SeasonId(2);

    @Test
    void localListenersAndOtherRolesNeverForward() {
        assertTrue(InstanceProgress.forward(ServerRole.INSTANCE, () -> false));
        for (var role : ServerRole.values()) {
            assertFalse(InstanceProgress.forward(role, () -> true));
            if (role != ServerRole.INSTANCE)
                assertFalse(InstanceProgress.forward(role, () -> false));
        }
    }

    @Test
    void returnIsOrderedAndDoesNotReapplyAfterRejoining() {
        var state =
                new AtomicReference<>(
                        List.of(
                                "1 harbor:boss/other",
                                "2 harbor:item/food/clam_soup",
                                "2 harbor:fish/trench_lord",
                                "2 harbor:boss/trench_lord_raid",
                                "2 harbor:item/food/clam_soup",
                                "bad"));
        var applied = new ArrayList<HarborId>();
        for (int i = 0; i < 2; i++)
            InstanceProgress.OBJECTIVES.replay(state.get(), SEASON, applied::add, state::set);
        assertEquals(
                List.of(
                        HarborId.parse("item/food/clam_soup"),
                        HarborId.parse("boss/trench_lord_raid"),
                        HarborId.parse("item/food/clam_soup")),
                applied);
        assertTrue(state.get().isEmpty());
    }

    @Test
    void collectionOnlyAcceptsFishAndRetainsUnfinishedEntries() {
        var entries =
                List.of(
                        "2 harbor:boss/trench_lord_raid",
                        "2 harbor:fish/trench_lord",
                        "2 harbor:fish/other");
        var remaining = new AtomicReference<>(entries);
        var applied = new ArrayList<HarborId>();
        assertThrows(
                IllegalStateException.class,
                () ->
                        InstanceProgress.COLLECTION.replay(
                                entries,
                                SEASON,
                                id -> {
                                    if (id.name().equals("other"))
                                        throw new IllegalStateException();
                                    applied.add(id);
                                },
                                remaining::set));
        assertEquals(List.of(entries.getLast()), remaining.get());
        InstanceProgress.COLLECTION.replay(remaining.get(), SEASON, applied::add, remaining::set);
        assertEquals(
                List.of(HarborId.parse("fish/trench_lord"), HarborId.parse("fish/other")), applied);
        assertTrue(remaining.get().isEmpty());
    }
}
