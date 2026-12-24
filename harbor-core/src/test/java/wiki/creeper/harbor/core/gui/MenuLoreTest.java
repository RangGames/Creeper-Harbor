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

    @Test
    void keepsActionsColorsAndBreaksWithoutExtraGaps() {
        var action = wiki.creeper.harbor.core.api.ClickHints.decorate(Component.text("우클릭 먹기"));
        var output =
                MenuLore.tidy(
                        List.of(
                                Component.empty(),
                                Component.text("설명\n\n\n허기 회복", NamedTextColor.DARK_GRAY),
                                action,
                                Component.empty()));
        assertEquals(
                List.of("설명", "", "허기 회복", "\ueba1 먹기"),
                output.stream().map(MenuLoreTest::plain).toList());
        assertEquals(
                0xD3D3D3,
                java.util.Objects.requireNonNull(output.getFirst().children().getFirst().color())
                        .value());
        assertEquals(output, MenuLore.tidy(output));
    }

    @Test
    void wrapsContinuousTextWithoutLosingCharacters() {
        String name = "바다".repeat(30) + "🐟";
        var out = MenuLore.tidy(List.of(Component.text(name)));
        assertTrue(out.stream().allMatch(c -> MenuLore.width(plain(c)) <= MenuLore.MAX_WIDTH));
        assertEquals(
                name,
                out.stream()
                        .map(MenuLoreTest::plain)
                        .collect(java.util.stream.Collectors.joining()));
    }

    @Test
    void leavesCustomFontsAndNonTextComponentsIntact() {
        var badge =
                Component.text("사용처".repeat(15))
                        .font(net.kyori.adventure.key.Key.key("harbor:usage"));
        var text = Component.translatable("item.minecraft.cod");
        var out = MenuLore.tidy(List.of(badge, text));
        assertEquals(2, out.size());
        assertEquals(badge.font(), out.getFirst().font());
        assertSame(text, out.getLast());
    }

    @Test
    void avoidsOverflowOnLargeLore() {
        var input = java.util.Collections.<Component>nCopies(140, Component.text("가".repeat(35)));
        assertSame(input, MenuLore.tidy(input));
    }
}
