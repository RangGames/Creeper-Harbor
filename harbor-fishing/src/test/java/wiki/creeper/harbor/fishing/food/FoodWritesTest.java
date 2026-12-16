package wiki.creeper.harbor.fishing.food;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class FoodWritesTest {
    @Test
    void overridesAndClearAreOrderedAcrossHandoff() {
        var writes = new FoodWrites();
        var effects = new ArrayList<String>();
        var player = UUID.randomUUID();
        var first = new CompletableFuture<Void>();
        var second = new CompletableFuture<Void>();
        var f1 =
                writes.append(
                        player,
                        () -> {
                            effects.add("first");
                            return first;
                        });
        var f2 =
                writes.append(
                        player,
                        () -> {
                            effects.add("feast");
                            return second;
                        });
        var f3 =
                writes.append(
                        player,
                        () -> {
                            effects.add("clear");
                            return CompletableFuture.completedFuture(null);
                        });
        assertFalse(f1.isDone());
        assertFalse(f2.isDone());
        assertFalse(f3.isDone());
        assertTrue(
                writes.append(UUID.randomUUID(), () -> CompletableFuture.completedFuture(null))
                        .isDone());
        assertEquals(List.of("first"), effects);
        first.complete(null);
        assertTrue(f1.isDone());
        assertEquals(List.of("first", "feast"), effects);
        second.complete(null);
        assertTrue(f2.isDone());
        assertTrue(f3.isDone());
        assertEquals(List.of("first", "feast", "clear"), effects);
    }

    @Test
    void failedWriteDoesNotPreventNextMeal() {
        var writes = new FoodWrites();
        var id = UUID.randomUUID();
        var first = new CompletableFuture<Void>();
        var failed = writes.append(id, () -> first);
        var next = writes.append(id, () -> CompletableFuture.completedFuture(null));
        first.completeExceptionally(new IllegalStateException("expected"));
        assertTrue(failed.isCompletedExceptionally());
        assertTrue(next.isDone());
        assertFalse(next.isCompletedExceptionally());
    }
}
