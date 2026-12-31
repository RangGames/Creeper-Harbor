package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class QualityStarsTest {
    @Test
    void ratingAndFallback() {
        for (int i = 0; i <= 5; i++) {
            Component raw = Component.text("★".repeat(i) + "☆".repeat(5 - i));
            Component result = QualityStars.decorate(raw, true);
            String glyphs = "".repeat(i) + "".repeat(5 - i);
            assertEquals(glyphs, PlainTextComponentSerializer.plainText().serialize(result));
            assertEquals(45f, GlyphText.width(result));
            assertEquals(45f, InventoryText.Face.COMPACT.width(glyphs));
            assertSame(raw, QualityStars.decorate(raw, false));
        }
        assertEquals(QualityStars.UI_FONT, QualityStars.full(true).font());
    }

    @Test
    void preserveMarkersAndNumbers() {
        assertEquals(
                "★ <name> ★ 급변 어종 <quality_star>1 <quality_star><stars> <quality_star><quality>",
                QualityStars.template("★ <name> ★ 급변 어종 ★1 ★<stars> ★<quality>"));
        assertEquals(
                "3 이상",
                PlainTextComponentSerializer.plainText()
                        .serialize(QualityStars.decorate(Component.text("★3 이상"), true)));
    }
}
