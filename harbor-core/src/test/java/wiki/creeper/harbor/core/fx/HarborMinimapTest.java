package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.fx.FxShared;

class HarborMinimapTest {
    @Test
    void onlyTheSurveyedHarborIsVisible() {
        assertTrue(HarborMinimap.covered("harbor_main", -512, 512));
        assertFalse(HarborMinimap.covered("harbor_main", 0, 512.01));
        assertFalse(HarborMinimap.covered("harbor_main", -512.1, 0));
        assertFalse(HarborMinimap.covered("island", 0, 0));
    }

    @Test
    void mapFlagsDoNotOverlapOtherWidgets() {
        int other =
                FxShared.W_FISHING
                        | FxShared.W_CARD
                        | FxShared.W_SHIP
                        | FxShared.W_PLAYER
                        | FxShared.W_BOSS
                        | FxShared.W_COMBO;
        assertEquals(0, other & FxShared.W_MAP_MASK);
        assertEquals(0, HarborMinimap.bits(-3, FxShared.W_MAP_TACKLE));
        assertEquals(FxShared.W_MAP, HarborMinimap.bits(2, 0));
        assertEquals(
                FxShared.W_MAP | FxShared.W_MAP_SMALL | FxShared.W_MAP_TACKLE,
                HarborMinimap.bits(1, FxShared.W_MAP_TACKLE));
        assertEquals(
                FxShared.W_MAP | FxShared.W_MAP_LARGE | FxShared.W_MAP_SHIPYARD,
                HarborMinimap.bits(3, FxShared.W_MAP_SHIPYARD));
    }
}
