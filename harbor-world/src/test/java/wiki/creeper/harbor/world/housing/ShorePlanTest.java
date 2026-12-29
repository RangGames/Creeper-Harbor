package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ShorePlanTest {
    @Test
    void stages() {
        int[] sizes = {32, 48, 64, 80, 100, 128};
        assertArrayEquals(
                new int[] {0, 128, 256, 384, 512, 768},
                Arrays.stream(sizes).map(ShorePlan::limit).toArray());
    }

    @Test
    void protectOnlyCoastAndSeaAndKeepLaneOpen() {
        var p = new ShorePlan(-5, 15);
        assertFalse(p.blocked(0, -4, true));
        assertTrue(p.blocked(-1, -1, false));
        assertFalse(p.blocked(-1, 0, true));
        assertTrue(p.blocked(-2, -2, false));
        assertTrue(p.blocked(-15, -2, true));
        assertTrue(p.blocked(-15, -12, false));
        assertFalse(p.blocked(-15, -1, true));
        assertTrue(new ShorePlan(4, 15).blocked(-15, 3, true));
        assertFalse(new ShorePlan(4, 15).blocked(-15, 3, false));
        assertFalse(new ShorePlan(0, 14).blocked(-6, 1, true));
    }

    @Test
    void userChoosesStartAndAllAdditionsStayConnected() {
        for (int cx : new int[] {-768, -256, 256, 768})
            for (int sign : new int[] {-1, 1}) {
                int cz = -256;
                int i = 0;
                while (new ShorePlan(i, 0).height(cx, cz) >= -2) i += sign;
                var start = new ShorePlan(i, 0);
                var empty = Set.<Integer>of();
                assertEquals(List.of(start), start.select(cx, cz, 48, empty, 1, p -> true));
                assertTrue(start.select(cx, cz, 32, empty, 1, p -> true).isEmpty());
                assertTrue(start.select(cx, cz, 48, empty, 65, p -> true).isEmpty());
                assertTrue(start.select(cx, cz, 48, empty, 16, p -> !p.equals(start)).isEmpty());
                var selected = start.select(cx, cz, 48, empty, 64, p -> p.z() != 1);
                assertEquals(64, selected.size());
                assertEquals(start, selected.getFirst());
                var visited = new HashSet<Integer>();
                for (var p : selected) {
                    assertTrue(
                            p.height(cx, cz) < -2
                                    && p.z() < 1
                                    && !p.lane()
                                    && p.x() >= -24
                                    && p.x() < 24);
                    assertTrue(
                            p.equals(start)
                                    || p.adjacent().stream()
                                            .anyMatch(n -> visited.contains(n.key())));
                    assertTrue(visited.add(p.key()));
                }
                assertTrue(start.select(cx, cz, 48, visited, 1, p -> true).isEmpty());
            }
    }

    @Test
    void cannotCreateAnIslandOrExtendIntoLaneOrPastQuota() {
        var start = new ShorePlan(23, 21);
        var used = new HashSet<Integer>();
        assertTrue(start.select(256, 256, 48, used, 1, p -> true).isEmpty());
        used.add(new ShorePlan(22, 21).key());
        for (int i = 0; i < 126; i++) used.add(new ShorePlan(-20 + i % 6, 21 - i / 6).key());
        assertEquals(List.of(start), start.select(256, 256, 48, used, 64, p -> true));
        used.add(start.key());
        assertTrue(new ShorePlan(23, 20).select(256, 256, 48, used, 1, p -> true).isEmpty());
        assertTrue(
                new ShorePlan(24, 21)
                        .select(256, 256, 48, Set.of(start.key()), 1, p -> true)
                        .isEmpty());
        assertTrue(
                new ShorePlan(4, 20)
                        .select(256, 256, 48, Set.of(new ShorePlan(5, 20).key()), 1, p -> true)
                        .isEmpty());
    }
}
