package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.InventoryText;

class AchievementBookTest {
    @Test
    void scopeUsesTheSpaceBetweenTitleAndPaging() {
        String frame = "업적  ·    ·  111/232";
        var fixed = Component.text(frame);
        String name = "CreeperLand_2026";
        assertEquals(name, AchievementBook.fitScope(name, fixed));
        String longName = AchievementBook.fitScope("조".repeat(60), fixed);
        assertTrue(longName.endsWith("…"));
        assertTrue(InventoryText.Face.COMPACT.width(frame + longName) <= InventoryText.TITLE_WIDTH);
    }
}
