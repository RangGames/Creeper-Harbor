package wiki.creeper.harbor.social.talk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.social.talk.BottleService.Action;
import wiki.creeper.harbor.social.talk.BottleStore.Status;

class BottleActionTest {
    @Test
    void heldLettersComeFirstEvenWhenSendingIsLocked() {
        assertEquals(Action.READ, Action.resolve(new Status(true, true), 0, 60));
        assertEquals(Action.READ, Action.resolve(new Status(true, false), 0, 60));
    }

    @Test
    void sentStaysLockedUntilTheDayChanges() {
        assertEquals(Action.SENT, Action.resolve(new Status(false, true), 7200, 60));
        assertEquals(Action.WRITE, Action.resolve(new Status(false, false), 7200, 60));
    }

    @Test
    void playtimeUnlocksAtTheExactConfiguredSecond() {
        Status empty = new Status(false, false);
        assertEquals(Action.LOCKED, Action.resolve(empty, 3599, 60));
        assertEquals(Action.WRITE, Action.resolve(empty, 3600, 60));
        assertEquals(Action.LOCKED, Action.resolve(empty, 3600, 90));
        assertEquals(Action.WRITE, Action.resolve(empty, 0, 0));
    }
}
