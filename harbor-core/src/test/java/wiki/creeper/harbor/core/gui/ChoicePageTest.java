package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ChoicePageTest {
    @Test
    void allThemesLeaveTheCrestAndPagingControlsFree() throws Exception {
        var source =
                Files.readString(
                        Path.of("src/main/java/wiki/creeper/harbor/core/gui/ChoiceMenu.java"));
        var names = Pattern.compile("(?m)^        ([A-Z_]+)[(]").matcher(source);
        int themes = 0;
        while (names.find()) {
            String theme = names.group(1);
            themes++;
            for (int size = 1; size <= 56; size++) {
                int seen = 0;
                for (int page = 0; seen < size; page++) {
                    var layout = new ChoicePage(size, page);
                    assertEquals(seen, layout.start());
                    assertTrue(layout.count() > 0);
                    Set<Integer> used = new HashSet<>(Set.of(13, 46, 52));
                    if (size > ChoicePage.CAPACITY) used.add(49);
                    for (int i = 0; i < layout.count(); i++) {
                        int slot = layout.slot(i, theme);
                        assertTrue(slot >= 0 && slot < layout.rows() * 9 && used.add(slot), theme);
                        seen++;
                    }
                }
                assertEquals(size, seen);
            }
        }
        assertEquals(25, themes);
    }

    @Test
    void destructiveActionsAndPodiumHaveTheirOwnPositions() {
        assertEquals(49, new ChoicePage(4, 0).slot(3, "FRIEND"));
        assertEquals(22, new ChoicePage(10, 0).slot(0, "SCORES"));
        assertEquals(49, new ChoicePage(4, 0).slot(3, "ROD"));
        assertEquals(29, new ChoicePage(2, 0).slot(0, "BOARD"));
        assertEquals(33, new ChoicePage(2, 0).slot(1, "BOARD"));
    }
}
