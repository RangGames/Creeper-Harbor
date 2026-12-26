package wiki.creeper.harbor.boss.instance;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotOffer;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotReady;

class RaidReceiptsTest {
    private final RaidReceipts receipts = new RaidReceipts();
    private final SlotOffer chosen = new SlotOffer("team-1", "host-a", 1);

    @Test
    void confirmationMustMatchHostRequestAndCell() {
        var first = receipts.expect(chosen);
        var second = receipts.expect(new SlotOffer("team-2", "host-a", 2));
        receipts.accept("host-b", new SlotReady("team-1", 1));
        receipts.accept("host-a", new SlotReady("unknown", 1));
        receipts.accept("host-a", new SlotReady("team-1", 2));
        assertFalse(first.isDone());
        assertFalse(second.isDone());
        receipts.accept("host-a", new SlotReady("team-1", 1));
        assertTrue(first.isDone());
        receipts.reject("team-1", new IllegalStateException());
        assertFalse(first.isCompletedExceptionally());
        assertFalse(second.isDone());
    }

    @Test
    void reconnectWindowIsCappedByTheActualPlaceHold() {
        assertEquals(60, RaidExit.rejoinSeconds(120, 1200));
        assertEquals(15, RaidExit.rejoinSeconds(15, 1200));
        assertEquals(0, RaidExit.rejoinSeconds(60, 0));
    }

    @Test
    void lateReceiptCannotReviveTimedOutTransfer() {
        var first = receipts.expect(chosen);
        assertThrows(IllegalStateException.class, () -> receipts.expect(chosen));
        receipts.reject("team-1", new IllegalStateException());
        receipts.accept("host-a", new SlotReady("team-1", 1));
        assertTrue(first.isCompletedExceptionally());
    }
}
