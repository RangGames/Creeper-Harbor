package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FurnitureColorTest {
    @Test
    void acceptsFullRgbAndDyeNames() {
        assertEquals(0, FurnitureColor.parse("#000000"));
        assertEquals(0xFFFFFF, FurnitureColor.parse("FFFFFF"));
        assertEquals(0x64B5F6, FurnitureColor.parse(" #64b5F6 "));
        assertEquals(0xF38BAA, FurnitureColor.parse("분홍색"));
        assertEquals(FurnitureColor.parse("light blue"), FurnitureColor.parse("하늘색"));
        assertEquals(FurnitureColor.parse("lime"), FurnitureColor.parse("연두"));
    }

    @Test
    void rejectsMalformedInput() {
        for (String value :
                new String[] {
                    "", " ", "#fff", "#00000000", "##00ff00", "-00001", "red#", "invalid"
                }) assertEquals(-1, FurnitureColor.parse(value));
    }
}
