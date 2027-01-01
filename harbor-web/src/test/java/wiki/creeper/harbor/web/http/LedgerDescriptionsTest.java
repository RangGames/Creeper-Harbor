package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.LedgerRecord;

class LedgerDescriptionsTest {
    private static Map<String, Object> row(
            Currency currency, String reason, String ref, long value, int cents) {
        return CoreRoutes.ledgerRow(
                new LedgerRecord(1, currency, value, 42, reason, ref, Instant.EPOCH, cents, 0),
                ContentSnapshot.empty());
    }

    @Test
    void everyReasonHasALabel() {
        for (var reason : LedgerReason.values())
            assertNotEquals("기타 거래", LedgerDescriptions.label(reason.name()));
    }

    @Test
    void mulbineul() {
        var m = row(Currency.MULBINEUL, "LEVEL_UP", "lvl:2:private:30", 1, 0);
        assertEquals("level_up", m.get("reason"));
        assertEquals("lvl:2:private:30", m.get("ref_id"));
        assertEquals("레벨 달성 보상 · 시즌 2 · 레벨 30 · 물비늘 1 지급", m.get("reason_detail"));
        assertEquals(
                "스킬 투자금 환급 · 직업 계열 변경 · 물비늘 3 지급",
                row(Currency.MULBINEUL, "SKILL_REFUND", "line:private", 3, 0).get("reason_detail"));
    }

    @Test
    void gold() {
        assertEquals(
                "경매장 구매 대금 · 거래 #123 · 골드 1,200.25 차감",
                row(Currency.GOLD, "AUCTION_BUY", "auction:123", -1201, 75).get("reason_detail"));
        assertEquals(
                "일일 접속 시간 보상 · 2027-01-01 · 2단계 · 골드 500 지급",
                row(Currency.GOLD, "DAILY_PLAY", "daily:2027-01-01:1", 500, 0)
                        .get("reason_detail"));
        assertEquals(
                "수리 비용 환급 · 선박 · 골드 0.5 지급",
                row(Currency.GOLD, "REPAIR", "shiprepair:1:2", 0, 50).get("reason_detail"));
    }

    @Test
    void missingOrMalformedReference() {
        assertFalse(row(Currency.GOLD, "OLD_KEY", null, 0, 0).containsKey("ref_id"));
        for (String ref :
                new String[] {
                    "q:secret", "auction:secret", "auction:999999999999999999999999secret", ""
                }) {
            assertEquals(
                    "경매장 판매 대금 · 골드 30 지급",
                    row(Currency.GOLD, "AUCTION_SALE", ref, 30, 0).get("reason_detail"));
        }
    }
}
