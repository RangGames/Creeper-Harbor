package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Location;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;

class ReoBoatSceneTest {
    @Test
    void onlyTheQuickMenuOfferHasTheMarkedBoat() {
        QuestId menu = QuestId.parse("quest/region/reo_quick_menu");
        assertTrue(ReoBoatScene.matches(ReoIntro.REO, menu));
        assertFalse(ReoBoatScene.matches(NpcId.parse("npc/bawi"), menu));
        for (String step : new String[] {"meet", "tools", "wear"})
            assertFalse(
                    ReoBoatScene.matches(ReoIntro.REO, QuestId.parse("quest/region/reo_" + step)));
    }

    @Test
    void keelTurnsTowardsTheViewerAndHoldsForReading() {
        for (float yaw : new float[] {-180, -121, 0, 90, 175}) {
            var loc = new Location(null, 0, 0, 0, yaw, 12);
            var toward = loc.getDirection().multiply(-.94).toVector3f();
            var normal = new Vector3f(0, -1, 0);
            var first = ReoBoatScene.pose(loc, 10);
            assertTrue(first.getLeftRotation().transform(new Vector3f(normal)).dot(toward) < .2f);
            for (int t : new int[] {32, 42, 52}) {
                var reveal = ReoBoatScene.pose(loc, t);
                var eye = new Vector3f(toward).sub(reveal.getTranslation()).normalize();
                assertTrue(
                        reveal.getLeftRotation().transform(new Vector3f(normal)).dot(eye) > .99f);
                assertEquals(.4f, reveal.getScale().x, .001f);
            }
            assertTrue(ReoBoatScene.pose(loc, 68).getScale().x < .02f);
        }
    }
}
