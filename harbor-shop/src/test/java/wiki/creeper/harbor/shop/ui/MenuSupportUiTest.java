package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class MenuSupportUiTest {
    @Test
    void blackDyeShowsThreeSamplesAndKeepsItsOriginalHex() {
        var label = Component.text("■■■ #1d1d21");
        var result = DyeMenu.visibleSample(label, 0x1d1d21);
        assertEquals(
                "\ue712\ue712\ue712 #1d1d21",
                PlainTextComponentSerializer.plainText().serialize(result));
        assertEquals(label, DyeMenu.visibleSample(label, 0x1b2a4a));
    }

    @Test
    void onlyMissingPearlsAreReported() {
        assertEquals(300, MenuSupport.shortfall(0, 300));
        assertEquals(1, MenuSupport.shortfall(299, 300));
        assertEquals(0, MenuSupport.shortfall(300, 300));
        assertEquals(0, MenuSupport.shortfall(450, 300));
        assertEquals(0, MenuSupport.shortfall(0, 0));
    }
}
