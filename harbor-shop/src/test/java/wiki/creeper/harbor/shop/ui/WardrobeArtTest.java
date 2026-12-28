package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.data.ShopProfile;

class WardrobeArtTest {
    private static void checkHeader(TextComponent title, int index) {
        assertEquals(0xe100 + index, title.content().charAt(3));
        assertEquals(0xe006, title.content().charAt(4));
        assertEquals(0xe120 + index, title.content().charAt(5));
    }

    @Test
    void everyHubHeightAndCategoryHasItsOwnPanelOrLabel() {
        for (int rows = 2; rows <= 6; rows++) {
            var title = (TextComponent) WardrobeArt.hub(rows);
            checkHeader(title, 0);
            assertEquals(0xe010 + rows, title.content().charAt(1));
        }
        var labels = new HashSet<Character>();
        for (var category : CosmeticDef.Category.values()) {
            var text =
                    (TextComponent) WardrobeArt.list(category, List.of(), ShopProfile.EMPTY, 0, 1);
            char label = text.content().charAt(3);
            checkHeader(text, label - 0xe100);
            assertTrue(label >= 0xe102 && label <= 0xe112 && labels.add(label));
            if (category == CosmeticDef.Category.TITLE_FRAME) assertEquals(0xe108, label);
            assertTrue(text.content().endsWith("1/1"));
        }
        var all = (TextComponent) WardrobeArt.list(null, List.of(), ShopProfile.EMPTY, 9, 12);
        checkHeader(all, 1);
        assertTrue(all.content().endsWith("10/12"));
    }
}
