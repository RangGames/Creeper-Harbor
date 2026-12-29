package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.api.FishingSpot;

class SeaGuideUiTest {
    private static FishingSpot school(String key, boolean hidden, long movesAt) {
        return new FishingSpot(
                key,
                RegionId.parse("region/harbor"),
                "harbor_main",
                42,
                64,
                58,
                hidden,
                Instant.ofEpochSecond(movesAt));
    }

    @Test
    void aMovingSchoolCannotRedirectASelectionToAnotherRow() {
        var selected = school("Aa", false, 200);
        var other = school("BB", false, 200);
        var moved = school("Aa", false, 250);
        var token = SeaReport.token(selected);
        assertEquals(token, SeaReport.token(other));
        assertTrue(SeaReport.selected(List.of(other, selected), token, null).isEmpty());
        assertEquals(
                selected,
                SeaReport.selected(List.of(other, selected), token, selected).orElseThrow());
        assertTrue(SeaReport.selected(List.of(other, moved), token, selected).isEmpty());
        assertTrue(SeaReport.selected(List.of(moved), token, null).isEmpty());
        assertEquals(selected, SeaReport.selected(List.of(selected), token, null).orElseThrow());
        assertTrue(SeaReport.selected(List.of(), token, selected).isEmpty());
    }

    @Test
    void onlyPublicSchoolsThatHaveNotMovedAppear() {
        var now = Instant.ofEpochSecond(200);
        assertTrue(SeaGuide.visible(school("a", false, 201), now));
        assertFalse(SeaGuide.visible(school("a", false, 200), now));
        assertFalse(SeaGuide.visible(school("a", true, 201), now));
    }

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
