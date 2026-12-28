package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SeaGuideUiTest {
    @Test
    void pointsFromPlayerToSchool() {
        assertEquals("현재 위치", SeaGuide.bearing(0, 0));
        assertEquals("북쪽", SeaGuide.bearing(0, -100));
        assertEquals("남쪽", SeaGuide.bearing(0, 100));
        assertEquals("서쪽", SeaGuide.bearing(-100, 0));
        assertEquals("동쪽", SeaGuide.bearing(100, 0));
        assertEquals("동쪽", SeaGuide.bearing(100, 1));
        assertEquals("남서쪽", SeaGuide.bearing(-40, 40));
        assertEquals("북서쪽", SeaGuide.bearing(-40, -40));
        assertEquals("북동쪽", SeaGuide.bearing(40, -40));
        assertEquals("남동쪽", SeaGuide.bearing(40, 40));
    }

    @Test
    void pageLinksClampWhenSchoolsMove() {
        assertEquals(0, SeaReport.pageIndex("page-1", 3));
        assertEquals(1, SeaReport.pageIndex("page-2", 3));
        assertEquals(1, SeaReport.pageIndex("page-3", 2));
        assertEquals(0, SeaReport.pageIndex("page-0", 2));
        assertEquals(0, SeaReport.pageIndex("page-99999999999", 2));
    }
}
