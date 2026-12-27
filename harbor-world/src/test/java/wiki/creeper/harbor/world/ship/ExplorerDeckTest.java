package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ExplorerDeckTest {
    @Test
    void stableDeckKeepsHelmExposedAndDoesNotCarryOnBob() {
        double y = ExplorerDeck.level(29.129, 29.08576431274414);
        assertEquals(29.0625, y);
        assertEquals(y, ExplorerDeck.level(29.12899364546, 29.08576431274414));
        assertEquals(y, y - ExplorerDeck.SIZE + (float) ExplorerDeck.SIZE);
        var old = new ExplorerDeck.Pose(-126.5, y, -39.5, 0);
        assertFalse(
                ExplorerDeck.travelling(old, new ExplorerDeck.Pose(-126.5, y + 0.0625, -39.5, 0)));
        assertFalse(
                ExplorerDeck.travelling(
                        old, new ExplorerDeck.Pose(-126.4999, y, -39.5, 2 * Math.PI)));
        assertTrue(ExplorerDeck.travelling(old, new ExplorerDeck.Pose(-126.4, y, -39.5, 0)));
        assertTrue(ExplorerDeck.travelling(old, new ExplorerDeck.Pose(-126.5, y, -39.5, 0.25)));
    }

    @Test
    void departureNeverRaisesTheDeckThroughStandingFeet() {
        var initial = new ExplorerDeck.Pose(-41.5, 29, -43.5, Math.toRadians(155));
        var idle = new ExplorerDeck.Pose(-41.5, 29.0625, -43.5, initial.yaw());
        var moved = new ExplorerDeck.Pose(-41.5948, 29.0625, -43.7034, initial.yaw());
        assertEquals(initial, ExplorerDeck.stablePose(initial, idle));
        var actual = ExplorerDeck.stablePose(initial, moved);
        assertEquals(initial.y(), actual.y());
        assertEquals(moved.x(), actual.x());
        assertEquals(moved.z(), actual.z());
        assertTrue(actual.supports(-43.3448, 29, -44.5534));
        var turned = new ExplorerDeck.Pose(moved.x(), 29.0625, moved.z(), Math.PI);
        assertEquals(initial.y(), ExplorerDeck.stablePose(actual, turned).y());
        assertEquals(turned.yaw(), ExplorerDeck.stablePose(actual, turned).yaw());
        var changedLevel = new ExplorerDeck.Pose(moved.x(), 29.25, moved.z(), Math.PI);
        assertEquals(changedLevel, ExplorerDeck.stablePose(actual, changedLevel));
    }

    @Test
    void oneMissingGroundPacketCannotDropAStationaryPassenger() {
        assertTrue(ExplorerDeck.standing(true, 0, 0));
        assertTrue(ExplorerDeck.standing(false, 0, -0.0784));
        assertTrue(ExplorerDeck.standing(false, -1.0 / 512, 0));
        assertFalse(ExplorerDeck.standing(false, 0, 0.42));
        assertFalse(ExplorerDeck.standing(false, 0, -0.23));
        assertFalse(ExplorerDeck.standing(false, 0.06, 0));
        assertFalse(ExplorerDeck.standing(false, -0.08, -0.0784));
    }

    @Test
    void sixTilesSupportPlayerFootprintAtAllHeadings() {
        assertEquals(6, ExplorerDeck.ACROSS.size() * ExplorerDeck.ALONG.size());
        double reach = ExplorerDeck.SIZE / 2 + 0.3;
        for (int heading = 0; heading < 360; heading++) {
            var pose = new ExplorerDeck.Pose(-700, 64.1, 350, Math.toRadians(heading));
            for (int i = -12; i <= 12; i++)
                for (int j = -16; j <= 16; j++) {
                    double x = pose.worldX(i / 8.0, j / 8.0), z = pose.worldZ(i / 8.0, j / 8.0);
                    boolean support = false;
                    for (double side : ExplorerDeck.ACROSS)
                        for (double along : ExplorerDeck.ALONG) {
                            if (Math.abs(x - pose.worldX(side, along)) < reach
                                    && Math.abs(z - pose.worldZ(side, along)) < reach)
                                support = true;
                        }
                    assertTrue(support);
                }
        }
    }

    @Test
    void forwardMotionAndTurnPreserveLocalPosition() {
        var old = new ExplorerDeck.Pose(3, 64, 5, Math.toRadians(179));
        var next = new ExplorerDeck.Pose(2.9, 64.1, 4.7, Math.toRadians(-179));
        double x = old.worldX(-1.25, 1.7), z = old.worldZ(-1.25, 1.7);
        assertTrue(old.supports(x, 64, z));
        assertEquals(next.worldX(-1.25, 1.7), next.worldX(old.side(x, z), old.forward(x, z)), 1e-8);
        assertEquals(next.worldZ(-1.25, 1.7), next.worldZ(old.side(x, z), old.forward(x, z)), 1e-8);
        assertFalse(old.supports(x, 63, z));
        assertFalse(old.supports(x, 65, z));
        assertFalse(old.supports(old.worldX(1.9, 0), 64, old.worldZ(1.9, 0)));
        assertFalse(old.supports(old.worldX(0, 2.4), 64, old.worldZ(0, 2.4)));
    }
}
