package wiki.creeper.harbor.collection.display;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class PlotOperationsTest {
    @Test
    void aReplacementWaitsForOutstandingEditsButOtherPlotsDoNot() {
        var queue = new PlotOperations(Runnable::run);
        var steps = new ArrayList<String>();
        var database = new CompletableFuture<Boolean>();
        var first =
                queue.submit(
                        1,
                        () -> {
                            steps.add("old");
                            return database;
                        });
        var clear =
                queue.submit(
                        1,
                        () -> {
                            steps.add("remove");
                            return CompletableFuture.completedFuture(true);
                        });
        var add =
                queue.submit(
                        1,
                        () -> {
                            steps.add("new");
                            return CompletableFuture.completedFuture(true);
                        });
        var other =
                queue.submit(
                        2,
                        () -> {
                            steps.add("other");
                            return CompletableFuture.completedFuture(true);
                        });
        assertTrue(other.join());
        assertFalse(clear.isDone());
        assertTrue(first.cancel(false));
        assertFalse(add.isDone());
        database.complete(true);
        assertTrue(add.join());
        assertEquals(List.of("old", "other", "remove", "new"), steps);
    }

    @Test
    void aFailedLoadDoesNotPoisonLaterRequests() {
        var queue = new PlotOperations(Runnable::run);
        var failure = new CompletableFuture<Void>();
        var read = queue.submit(4, () -> failure);
        var reload = queue.submit(4, () -> CompletableFuture.completedFuture("loaded"));
        failure.completeExceptionally(new IllegalStateException("unloaded"));
        assertTrue(read.isCompletedExceptionally());
        assertEquals("loaded", reload.join());
    }

    @Test
    void theNextOperationCanStartFromTheCompletionCallback() {
        var queue = new PlotOperations(Runnable::run);
        var io = new CompletableFuture<Void>();
        var result =
                queue.submit(2, () -> io)
                        .thenApply(
                                ignored ->
                                        queue.submit(
                                                        2,
                                                        () ->
                                                                CompletableFuture.completedFuture(
                                                                        true))
                                                .isDone());
        io.complete(null);
        assertTrue(result.join());
    }
}
