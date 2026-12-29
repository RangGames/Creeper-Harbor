package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;

class DockMenuTest {
    private static PlotInfo plot(long id, UUID owner, VisitPolicy policy) {
        return new PlotInfo(
                id,
                owner,
                "NewName",
                0,
                0,
                32,
                "cherry",
                policy,
                0,
                "harbor_islands",
                0,
                0,
                31,
                31,
                0,
                65,
                0,
                0,
                Set.of());
    }

    @Test
    void galleryVisitsFollowTheOriginalOwnerAndPublicPlotOnly() {
        var owner = UUID.randomUUID();
        var fish = new GalleryRecords.Exhibit("fish/mackerel", 27.4, 2, "항구에서");
        var selected = new GalleryRecords.Stop(7, owner, "OldName", fish, false);
        assertTrue(selected.matches(plot(7, owner, VisitPolicy.PUBLIC)));
        assertFalse(selected.matches(plot(7, UUID.randomUUID(), VisitPolicy.PUBLIC)));
        assertFalse(selected.matches(plot(8, owner, VisitPolicy.PUBLIC)));
        assertFalse(selected.matches(plot(7, owner, VisitPolicy.MEMBERS)));
        assertFalse(selected.matches(plot(7, owner, VisitPolicy.PRIVATE)));
    }

    @Test
    void storyUsesTheSameCodePointAndControlRulesAsTheCommand() {
        assertTrue(CatchGallery.validStory("🐟".repeat(60)));
        assertFalse(CatchGallery.validStory("🐟".repeat(61)));
        assertFalse(CatchGallery.validStory("   "));
        assertFalse(CatchGallery.validStory("앞\n뒤"));
        assertFalse(CatchGallery.validStory("앞\t뒤"));
    }

    @Test
    void visitorInputIsOneAccountNameAndCannotInjectAnAction() {
        assertTrue(DockPeople.validName("a"));
        assertTrue(DockPeople.validName("A_0".repeat(5) + "x"));
        assertFalse(DockPeople.validName(""));
        assertFalse(DockPeople.validName("a".repeat(17)));
        assertFalse(DockPeople.validName("Test 제거"));
        assertFalse(DockPeople.validName("A\nB"));
        assertFalse(DockPeople.validName("/부두"));
    }
}
