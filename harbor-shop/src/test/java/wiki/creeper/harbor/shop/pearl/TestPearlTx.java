package wiki.creeper.harbor.shop.pearl;

import java.sql.Connection;

/** Construct a transaction with the same ledger as the live manager. */
public final class TestPearlTx {
    private TestPearlTx() {}

    public static PearlTx open(Connection c) {
        return new PearlTx(c, new PearlLedger());
    }
}
