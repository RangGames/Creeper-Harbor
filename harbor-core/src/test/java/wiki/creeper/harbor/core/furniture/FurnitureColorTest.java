package wiki.creeper.harbor.core.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.DyeColor;
import org.bukkit.event.inventory.ClickType;
import org.junit.jupiter.api.Test;

class FurnitureColorTest {
    @Test
    void onlyPlainOrShiftedMouseClicksSelectAnItem() {
        var accepted =
                Set.of(
                        ClickType.LEFT,
                        ClickType.RIGHT,
                        ClickType.SHIFT_LEFT,
                        ClickType.SHIFT_RIGHT);
        for (var click : ClickType.values()) {
            assertEquals(accepted.contains(click), FurniturePalette.selects(click), click.name());
        }
    }

    @Test
    void paletteMatchesTheCatalogSlotsAndTypedColorNames() {
        int[] slots = {0, 1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, 16, 17};
        String[] names = {
            "빨간색", "주황색", "노란색", "연두색", "초록색", "청록색", "하늘색", "파란색",
            "보라색", "자홍색", "분홍색", "갈색", "흰색", "연회색", "회색", "검은색"
        };
        assertEquals(slots.length, FurnitureColor.PALETTE.size());
        assertEquals(Set.of(DyeColor.values()), Set.copyOf(FurnitureColor.PALETTE));
        for (int i = 0; i < slots.length; i++) {
            DyeColor dye = FurnitureColor.PALETTE.get(i);
            assertEquals(slots[i], FurnitureColor.colorSlot(i));
            assertEquals(dye.getColor().asRGB(), FurnitureColor.parse(names[i]), names[i]);
            assertEquals(dye.getColor().asRGB(), FurnitureColor.parse(dye.name()));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> FurnitureColor.colorSlot(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> FurnitureColor.colorSlot(16));
    }

    @Test
    void allChannelsBrightenMonotonicallyAcrossFiveRows() {
        assertEquals(0, FurnitureColor.percentage(22));
        for (DyeColor dye : FurnitureColor.PALETTE) {
            int rgb = dye.getColor().asRGB();
            int previous = 0;
            for (int slot = 0; slot < 45; slot++) {
                int percent = FurnitureColor.percentage(slot);
                assertEquals(-88 + 4 * slot, percent);
                int current = FurnitureColor.shade(rgb, percent);
                if (slot == 22) assertEquals(rgb, current);
                for (int shift = 0; shift <= 16; shift += 8) {
                    assertTrue(((current >>> shift) & 255) >= ((previous >>> shift) & 255));
                }
                previous = current;
            }
        }
        assertThrows(IndexOutOfBoundsException.class, () -> FurnitureColor.percentage(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> FurnitureColor.percentage(45));
    }

    @Test
    void cyanReproducesAllFortyFivePreviewShades() {
        int cyan = FurnitureColor.parse("청록색");
        var shades = new HashSet<Integer>();
        for (int slot = 0; slot < 45; slot++) {
            shades.add(FurnitureColor.shade(cyan, FurnitureColor.percentage(slot)));
        }
        assertEquals(45, shades.size());
        assertEquals(0x031313, FurnitureColor.shade(cyan, -88));
        assertEquals(0x159696, FurnitureColor.shade(cyan, -4));
        assertEquals(0x169C9C, FurnitureColor.shade(cyan, 0));
        assertEquals(0x1FA0A0, FurnitureColor.shade(cyan, 4));
        assertEquals(0xE3F3F3, FurnitureColor.shade(cyan, 88));
    }

    @Test
    void rgbInterpolationRoundsTheFinalChannelAndIncludesBothEndpoints() {
        assertEquals(0x000000, FurnitureColor.shade(0xABCDEF, -100));
        assertEquals(0xFFFFFF, FurnitureColor.shade(0x012345, 100));
        assertEquals(0x010280, FurnitureColor.shade(0x0103FF, -50));
        assertEquals(0x8081FF, FurnitureColor.shade(0x0002FF, 50));
        assertThrows(IllegalArgumentException.class, () -> FurnitureColor.shade(0, 101));
        assertThrows(IllegalArgumentException.class, () -> FurnitureColor.shade(0, -101));
    }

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
