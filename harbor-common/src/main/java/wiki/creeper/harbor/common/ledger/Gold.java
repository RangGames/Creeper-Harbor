package wiki.creeper.harbor.common.ledger;

import java.math.BigDecimal;
import java.util.Locale;

/** Fixed-point gold. Existing whole-gold APIs retain their unit. */
public final class Gold {
    private Gold() {}

    public static String format(long whole, int cents) {
        return String.format(Locale.ROOT, "%,d", whole)
                + (cents == 0 ? "" : String.format(Locale.ROOT, ".%02d", cents));
    }

    public static String price(long cents) {
        return BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
    }

    public static BigDecimal decimal(long whole, int cents) {
        return BigDecimal.valueOf(whole).add(BigDecimal.valueOf(cents, 2));
    }

    public record Change(long delta, int after, int adjustment) {}

    public static Change change(long delta, int cents, int before) {
        int sum = before + cents;
        int after = Math.floorMod(sum, 100);
        return new Change(Math.addExact(delta, Math.floorDiv(sum, 100)), after, after - before);
    }
}
