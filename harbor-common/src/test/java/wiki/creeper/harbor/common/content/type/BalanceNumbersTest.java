package wiki.creeper.harbor.common.content.type;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class BalanceNumbersTest {
    @Test
    void numbersBelongToTheirOwnSnapshot() {
        var first = Balance.of(Map.of("n", "1_200.5", "bad", "text", "flag", "true", "other", 5));
        var next = Balance.of(Map.of("n", "-3.25e1"));
        assertEquals(1200.5, first.number("n", 0));
        assertEquals(1201, first.integer("n", 0));
        assertEquals(-32.5, next.number("n", 0));
        assertEquals("1_200.5", first.string("n").orElseThrow());
        assertTrue(first.bool("flag", false));
        assertEquals(100, first.number("bad", 100));
        assertEquals(101, first.number("bad", 101));
        assertEquals(102, first.number("other", 102));
        assertEquals(103, next.number("missing", 103));
    }
}
