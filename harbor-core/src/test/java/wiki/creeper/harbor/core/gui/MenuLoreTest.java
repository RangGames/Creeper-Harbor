package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class MenuLoreTest {

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    @Test
    void shortLineIsKept() {
        Component line = Component.text("클릭 구매", NamedTextColor.GRAY);
        assertSame(line, MenuLore.wrap(line).get(0));
    }

    @Test
    void longLineSplitsAtSpacesIntoEvenLines() {
        Component line =
                Component.text("인벤토리의 물고기를 모두 넣습니다 ", NamedTextColor.GRAY)
                        .append(Component.text("잠근 물고기는 넣지 않습니다", NamedTextColor.YELLOW));
        List<Component> out = MenuLore.wrap(line);
        assertEquals(2, out.size());
        for (Component c : out) {
            String text = plain(c);
            assertTrue(MenuLore.width(text) <= MenuLore.MAX_WIDTH, text);
            assertEquals(text.strip(), text);
        }
        assertEquals(
                plain(line).replace(" ", ""),
                (plain(out.get(0)) + plain(out.get(1))).replace(" ", ""));
        // The second run keeps its colour on the new line
        Component last = out.get(1).children().get(out.get(1).children().size() - 1);
        assertEquals(NamedTextColor.YELLOW, last.color());
    }
}
