package wiki.creeper.harbor.core.message;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class DialogRepliesTest {
    @Test
    void aNewPageReplacesTheOldOneAndOneAnswerConsumesAllButtons() {
        var replies = new DialogReplies();
        var viewer = UUID.randomUUID();
        var other = UUID.randomUUID();
        var first = replies.begin(viewer);
        var second = replies.begin(viewer);
        var independent = replies.begin(other);
        assertFalse(replies.active(first));
        assertFalse(replies.answer(first, viewer, 0, ""));
        assertFalse(replies.answer(second, other, 0, ""));
        assertTrue(replies.active(second));
        assertTrue(replies.answer(second, viewer, 0, ""));
        assertFalse(replies.answer(second, viewer, 0, ""));
        assertTrue(replies.answer(independent, other, 0, ""));
    }

    @Test
    void aPendingReadCannotReplaceAnotherInventoryOrAReconnectedSession() {
        var replies = new DialogReplies();
        var id = UUID.randomUUID();
        var reading = replies.begin(id);
        assertTrue(replies.active(reading));
        replies.forget(id);
        assertFalse(replies.active(reading));
        var reconnected = replies.begin(id);
        assertFalse(replies.answer(reading, id, 0, ""));
        assertTrue(replies.answer(reconnected, id, 0, ""));
    }

    @Test
    void aForeignClickDoesNotConsumeTheButtonAndAReplyMayOpenAnotherDialog() {
        var replies = new DialogReplies();
        var viewer = UUID.randomUUID();
        var result = new ArrayList<String>();
        var screen =
                replies.begin(
                        viewer,
                        (index, text) -> {
                            result.add(index + text);
                            var _ = replies.begin(viewer);
                        });
        assertFalse(replies.answer(screen, UUID.randomUUID(), 2, "other"));
        assertTrue(replies.answer(screen, viewer, 1, "ok"));
        assertFalse(replies.answer(screen, viewer, 0, "repeated"));
        assertEquals(List.of("1ok"), result);
    }

    @Test
    void aSlowReadAndAnUnansweredMenuExpireEvenBeforeCleanup() {
        var time = new AtomicLong(100);
        var replies = new DialogReplies(time::get);
        var id = UUID.randomUUID();
        var screen = replies.begin(id, (_, _) -> fail());
        time.addAndGet(DialogReplies.LIFETIME.toNanos());
        assertFalse(replies.active(screen));
        assertFalse(replies.answer(screen, id, 0, ""));
        var newer = replies.begin(id);
        replies.prune();
        assertTrue(replies.active(newer));
    }
}
