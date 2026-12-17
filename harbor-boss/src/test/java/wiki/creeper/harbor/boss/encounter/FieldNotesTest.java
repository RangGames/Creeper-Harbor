package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class FieldNotesTest {
    @Test
    void retriesAndRescues() {
        var n = FieldNotes.Notes.read("");
        n.add(Set.of("ram"), 1, 0);
        n.add(Set.of("ram", "sweep"), 2, 32000);
        n.add(Set.of("ram"), 0, 47000);
        var stored = FieldNotes.Notes.read(n.encode());
        assertEquals(3, stored.runs);
        assertEquals(32000, stored.best);
        assertEquals(3, stored.rescues);
        assertEquals(Set.of("ram", "sweep"), stored.moves);
    }
}
