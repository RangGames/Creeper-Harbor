package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.economy.content.StationDef;

class StoveGuideTest {
    @Test
    void usesRegisteredNameAndBlockCoordinatesEvenSouthOfZero() {
        var stove =
                new StationDef(
                        HarborId.parse("station/swamp_stove"),
                        StationDef.Kind.COOKING,
                        "늪지 요리 화로",
                        "harbor_main",
                        973.5,
                        48,
                        -897.5,
                        1,
                        1);
        assertEquals("늪지 요리 화로  (973, 48, -898)", StoveGuide.location(stove));
    }
}
