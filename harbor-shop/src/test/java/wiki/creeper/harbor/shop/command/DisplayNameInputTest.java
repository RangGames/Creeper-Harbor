package wiki.creeper.harbor.shop.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.order.ShopOrders;

class DisplayNameInputTest {
    private static final ShopSettings.NameChange RULE = new ShopSettings.NameChange(500, 2, 12);

    @Test
    void acceptsKoreanAndExistingAlphanumericNamesWithOrWithoutQuotes() {
        for (String name : List.of("바다별", "새벽", "SeaWind", "Blue7", "바다_7", "열두글자열두글자열두글자")) {
            for (String input : List.of(name, "'" + name + "'", "\"" + name + "\"")) {
                assertEquals(name, DisplayNameInput.parse(input));
                assertTrue(ShopOrders.validName(DisplayNameInput.parse(input), RULE));
            }
        }
    }

    @Test
    void invalidCharactersSpacesAndLengthNeverBypassTheOrderRule() {
        for (String input :
                List.of(
                        "",
                        "별",
                        "바 다",
                        "바다 ",
                        " 바다",
                        "바다\t별",
                        "'바 다'",
                        "'바다별",
                        "바다별'",
                        "별!",
                        "<gold>별",
                        "1234567890123",
                        "바다☆")) {
            assertFalse(ShopOrders.validName(DisplayNameInput.parse(input), RULE), input);
        }
    }
}
