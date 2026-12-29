package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class DialogPageTest {
    @Test
    void rowsCannotMoveUnderAnAlreadyDisplayedButton() {
        var names = new ArrayList<>(List.of("a", "b", "c"));
        var page = DialogPage.of(names, 0, 2);
        names.removeFirst();
        assertEquals(List.of("a", "b"), page.items());
        assertEquals(2, page.pages());
        assertThrows(UnsupportedOperationException.class, () -> page.items().clear());
        assertEquals(0, DialogPage.of(names, 1, 2).index());
    }

    @Test
    void emptyListsExactPagesAndLastRowHaveReachableDestinations() {
        for (int size = 0; size <= 101; size++) {
            var ids = IntStream.range(0, size).boxed().toList();
            for (int capacity : new int[] {1, 6, 8, 10, 12, Integer.MAX_VALUE}) {
                var last = DialogPage.of(ids, Integer.MAX_VALUE, capacity);
                assertEquals(last.index() + 1, last.pages());
                assertEquals(0, DialogPage.of(ids, -1, capacity).index());
                var all = new ArrayList<Integer>();
                for (int i = 0; i < last.pages(); i++) {
                    var page = DialogPage.of(ids, i, capacity);
                    if (size > 0) assertFalse(page.items().isEmpty());
                    all.addAll(page.items());
                }
                assertEquals(ids, all);
            }
        }
    }
}
