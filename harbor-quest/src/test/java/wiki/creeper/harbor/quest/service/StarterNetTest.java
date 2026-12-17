package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StarterNetTest {
    @Test
    void onlyDirectFirstArrivalsNeedTheFallback() {
        assertTrue(ReoIntro.needsDirectNet(false, false, false));
        assertFalse(ReoIntro.needsDirectNet(false, true, false));
        assertFalse(ReoIntro.needsDirectNet(true, false, false));
        assertFalse(ReoIntro.needsDirectNet(false, false, true));
    }
}
