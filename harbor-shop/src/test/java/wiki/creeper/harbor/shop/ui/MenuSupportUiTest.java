package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MenuSupportUiTest {
    @Test
    void onlyMissingPearlsAreReported() {
        assertEquals(300, MenuSupport.shortfall(0, 300));
        assertEquals(1, MenuSupport.shortfall(299, 300));
        assertEquals(0, MenuSupport.shortfall(300, 300));
        assertEquals(0, MenuSupport.shortfall(450, 300));
        assertEquals(0, MenuSupport.shortfall(0, 0));
    }
}
