package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class GalleryRecordsTest {
    @Test
    void scoreOrCatchesCanSetARecord() {
        assertFalse(new GalleryRecords.Personal(0, 0, 0, 0, 0).beaten());
        assertFalse(new GalleryRecords.Personal(2, 20, 10, 20, 10).beaten());
        assertTrue(new GalleryRecords.Personal(2, 20, 10, 21, 5).beaten());
        assertTrue(new GalleryRecords.Personal(2, 20, 10, 18, 11).beaten());
        assertEquals(
                2147483648L,
                new GalleryRecords.Personal(2, Integer.MAX_VALUE, 10, 18, 11).scoreTarget());
    }
}
