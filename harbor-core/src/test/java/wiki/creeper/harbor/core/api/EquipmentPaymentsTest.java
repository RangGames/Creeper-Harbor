package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;

class EquipmentPaymentsTest {
    @Test
    void chargesAndRefundsFitTheLedgerEvenAtTheLargestSeason() {
        UUID player = UUID.randomUUID();
        UUID nonce = UUID.randomUUID();
        for (var reason : List.of(LedgerReason.REPAIR, LedgerReason.ROD_ENCHANT)) {
            String ref = EquipmentPayments.reference(reason, Integer.MAX_VALUE, nonce);
            assertEquals(ref, EquipmentPayments.reference(reason, Integer.MAX_VALUE, nonce));
            assertNotEquals(ref, EquipmentPayments.reference(reason, 1, nonce));
            assertNotEquals(
                    ref, EquipmentPayments.reference(reason, Integer.MAX_VALUE, UUID.randomUUID()));
            assertEquals(ref, new LedgerEntry(player, Currency.GOLD, -1, reason, ref).refId());
            assertEquals(
                    ref + ":refund",
                    new LedgerEntry(player, Currency.GOLD, 1, reason, ref + ":refund").refId());
        }
    }
}
