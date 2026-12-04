package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Admin route scopes and the ledger time and reason parameters. */
class LedgerRoutesTest {

    @Test
    void scopedRoutesAreFoundByPath() {
        Router router = new Router();
        router.get("players/{id}", "public", r -> "x");
        router.get("ledger", "admin", LedgerRoutes.SCOPE, r -> "y");
        router.get("ledger/summary", "admin", LedgerRoutes.SCOPE, r -> "z");
        assertEquals(Optional.empty(), router.scope("/players/Steve"));
        assertEquals(Optional.of("ledger"), router.scope("/ledger"));
        assertEquals(Optional.of("ledger"), router.scope("/ledger/summary/"));
        assertEquals(Optional.empty(), router.scope("/nothing"));
    }

    @Test
    void tokensWithoutScopesHaveNone() {
        assertEquals(Set.of(), new ApiServer.Token("site", "t").scopes());
        assertEquals(Set.of("ledger"), new ApiServer.Token("mcp", "t", Set.of("ledger")).scopes());
    }

    @Test
    void timesAcceptSpansDatesAndInstants() throws Exception {
        assertNull(LedgerRoutes.time("", "since"));
        Instant day = LedgerRoutes.time("24h", "since");
        assertNotNull(day);
        long hours = Duration.between(day, Instant.now()).toHours();
        assertTrue(hours >= 23 && hours <= 24);
        assertEquals(
                Instant.parse("2026-12-04T09:00:00Z"),
                LedgerRoutes.time("2026-12-04T09:00:00Z", "since"));
        assertNotNull(LedgerRoutes.time("2026-12-04", "since"));
        assertNotNull(LedgerRoutes.time("2026-12-04T18:00", "since"));
        assertThrows(Router.ApiException.class, () -> LedgerRoutes.time("yesterday", "since"));
    }

    @Test
    void reasonsAreCheckedAndUpperCased() throws Exception {
        assertEquals(List.of(), LedgerRoutes.reasons(""));
        assertEquals(
                List.of("FISH_SELL", "ADMIN_GRANT"),
                LedgerRoutes.reasons("fish_sell, ADMIN_GRANT"));
        assertThrows(Router.ApiException.class, () -> LedgerRoutes.reasons("free_money"));
    }
}
