package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

class DialogHeaderTest {
    @Test
    void onlyTheVisibleHeadingGetsTheWarningButtonCounterweight() {
        for (Component title :
                List.of(
                        Component.text("파티 초대", NamedTextColor.GOLD),
                        Component.text("크리퍼랜드에 오신 걸 환영합니다!"),
                        Component.text("선단")
                                .append(Component.text("■").font(Key.key("harbor", "flag"))),
                        Component.translatable("menu.server_links"))) {
            Component header = DialogHeader.centered(title);
            assertFalse(header.hasStyling());
            assertEquals(2, header.children().size());
            TextComponent space =
                    assertInstanceOf(TextComponent.class, header.children().getFirst());
            assertEquals(Key.key("minecraft", "alt"), space.font());
            assertTrue(space.hasDecoration(TextDecoration.BOLD));
            assertEquals(" ".repeat(6), space.content());
            assertEquals(10 + 20, space.content().length() * (4 + 1));
            assertEquals(title, header.children().getLast());
        }
    }

    @Test
    void longTableMessagesKeepTheirFullTextOnNarrowScreens() {
        // 50 Hangul glyphs take 300 px, leaving 10 px per side on a 320 px screen.
        Component line = Component.text("가".repeat(50), NamedTextColor.WHITE);
        assertEquals(300f, GlyphText.width(line));
        var parts = DialogHeader.centered(line).children();
        assertEquals(
                List.of(
                        Component.text(GlyphText.space(10)).font(GlyphText.SPACE_FONT),
                        line,
                        Component.text(GlyphText.space(-20)).font(GlyphText.SPACE_FONT)),
                parts);
    }

    @Test
    void emptyHeadingsStayEmptyIncludingStyledPlaceholders() {
        for (Component blank :
                List.of(Component.empty(), Component.text(" ", NamedTextColor.WHITE))) {
            assertSame(blank, DialogHeader.centered(blank));
        }
    }
}
