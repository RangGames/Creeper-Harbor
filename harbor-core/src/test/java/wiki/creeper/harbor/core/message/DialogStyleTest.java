package wiki.creeper.harbor.core.message;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;

class DialogStyleTest {
    @Test
    void buttonsMeetContrastOnBothPackButtonSprites() {
        double background = luminance(TextColor.color(0xDCB98A));
        for (var color : NamedTextColor.NAMES.values()) {
            var rendered = DialogStyle.button(Component.text("label", color));
            assertTrue(
                    (background + .05) / (luminance(rendered.color()) + .05) >= 4.5,
                    color.toString());
        }
        assertNotEquals(
                DialogStyle.button(Component.text("yes", NamedTextColor.GREEN)).color(),
                DialogStyle.button(Component.text("no", NamedTextColor.RED)).color());
    }

    @Test
    void bitmapSamplesRetainExactRgbWhileTheirCaptionsRemainReadable() {
        var sample =
                Component.text("\ue711", TextColor.color(0xFFAABB)).font(Key.key("harbor:fleet"));
        var withLabel = sample.append(Component.text("#FFAABB"));
        var button = DialogStyle.button(withLabel);
        assertEquals(sample.color(), button.color());
        assertEquals(sample.font(), button.font());
        assertEquals(
                DialogStyle.button(Component.text("label")).color(),
                button.children().getFirst().color());
        assertNotEquals(
                button.children().getFirst().color(),
                DialogStyle.message(Component.text("label", NamedTextColor.GRAY)).color());
    }

    private static double luminance(TextColor rgb) {
        return 0.2126 * linear(rgb.red())
                + 0.7152 * linear(rgb.green())
                + 0.0722 * linear(rgb.blue());
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
