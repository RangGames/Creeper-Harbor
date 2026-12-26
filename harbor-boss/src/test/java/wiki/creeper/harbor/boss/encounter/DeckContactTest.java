package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.DeckMotion;
import wiki.creeper.harbor.boss.logic.Geometry;
import wiki.creeper.harbor.common.rig.Quat;
import wiki.creeper.harbor.common.rig.Vec3;

class DeckContactTest {
    @Test
    void rotatingTilesCoverTheCrewAtEveryCorner() {
        double combined = DeckFloor.WIDTH / 2 + .3;
        for (int yaw = 0; yaw < 360; yaw++) {
            for (int roll : new int[] {-15, 0, 15}) {
                var pose = new DeckMotion.Pose(0, roll, 0, yaw);
                for (int x : new int[] {-1, 1}) {
                    for (int z : new int[] {-1, 1}) {
                        double[] corner = pose.toWorld(x, 0, z);
                        assertTrue(Math.abs(corner[0]) < combined);
                        assertTrue(Math.abs(corner[2]) < combined);
                    }
                }
            }
        }
    }

    @Test
    void projectileCrossingSubmergedTargetCountsBetweenTicks() {
        assertEquals(.25, Geometry.sphereHit(-2, 0, 0, 2, 0, 0, 1), 1e-9);
        assertEquals(0, Geometry.sphereHit(0, 0, 0, 0, 0, 0, 1));
        assertEquals(-1, Geometry.sphereHit(2, 0, 0, 2, 0, 0, 1));
        assertEquals(-1, Geometry.sphereHit(2, 0, 0, 4, 0, 0, 1));
        assertEquals(-1, Geometry.sphereHit(-3, 0, 0, -2, 0, 0, 1));
        assertEquals(-1, Geometry.sphereHit(-2, 2, 0, 2, 2, 0, 1));
    }

    @Test
    void invisiblePartsFollowTheirAnimatedVisibleNeighbours() {
        var right =
                Objects.requireNonNull(
                        RigContacts.target("rig/boss/trench_lord", "fin_pectoral_right"));
        var left =
                Objects.requireNonNull(
                        RigContacts.target("rig/boss/trench_lord", "fin_pectoral_left"));
        assertEquals("body_1", right.display());
        assertEquals(-right.offset().x(), left.offset().x());
        var arm =
                Objects.requireNonNull(
                        RigContacts.target("rig/boss/trench_giant_squid", "tent_right_tip"));
        assertEquals("arm_0_tip", arm.display());
        Vec3 p = arm.center(new Vec3(0, 1, 0), Quat.rotY(90), Vec3.ONE.mul(4), Quat.entity(90, 0));
        assertEquals(0, p.x(), 1e-6);
        assertEquals(1, p.y(), 1e-6);
        assertEquals(10.0 / 16, p.z(), 1e-6);
        assertNull(RigContacts.target("rig/boss/trench_lord", "head"));
    }

    @Test
    void tenRaidersLandApartAndAvoidObstaclesAfterRejoining() {
        var occupied = new java.util.HashSet<DeckGround.Offset>();
        for (int i = 0; i < 10; i++) {
            var spot = Objects.requireNonNull(DeckGround.station(i, c -> c.dx() != 0));
            assertTrue(occupied.add(spot));
            assertTrue(spot.dx() != 0);
            assertEquals(spot, DeckGround.station(i, c -> c.dx() != 0));
        }
        assertNull(DeckGround.station(1, c -> c.dx() == 0 && c.dz() == 0));
        assertNull(DeckGround.station(0, c -> false));
    }

    @Test
    void visualRotationMatchesThePhysicalFloorThroughoutTheSpin() {
        for (int yaw = 0; yaw < 360; yaw += 3) {
            var pose = new DeckMotion.Pose(.34, -12, 3.5, yaw);
            float[] q = pose.quaternion();
            var rotation = new org.joml.Quaternionf(q[0], q[1], q[2], q[3]);
            var pos = rotation.transform(new org.joml.Vector3f(-9.5f, 2, -18.5f));
            double[] physical = pose.toWorld(-9.5, 2, -18.5);
            assertEquals(physical[0], pos.x, 1e-5);
            assertEquals(physical[1], pos.y + pose.heave(), 1e-5);
            assertEquals(physical[2], pos.z, 1e-5);
        }
    }
}
