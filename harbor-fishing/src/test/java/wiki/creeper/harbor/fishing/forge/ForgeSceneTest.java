package wiki.creeper.harbor.fishing.forge;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Cue;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Frame;

class ForgeSceneTest {
    @Test
    void hammerTravelsToAnvilAndOnlyFinalBlowRevealsOutcome() {
        for (int step = 0; step < Furnace.MAX; step++) {
            var ore = ForgeMenu.icon(step);
            var target = ForgeMenu.icon(step + 1);
            var win = ForgeScene.hammer(step, ore, target, true);
            var loss = ForgeScene.hammer(step, ore, target, false);
            checkFrames(win);
            checkFrames(loss);
            int impact = win.size() - 2;
            assertEquals(win.subList(0, impact), loss.subList(0, impact));
            var hits = new java.util.ArrayList<Integer>();
            int tick = 0;
            for (int i = 0; i <= impact; i++) {
                var frame = win.get(i);
                if (frame.cue() == Cue.STRIKE
                        || frame.cue() == Cue.THUD
                        || frame.cue() == Cue.WIN_HIT) {
                    hits.add(tick);
                    assertEquals(Cue.CONTACT, win.get(i - 1).cue());
                    assertEquals(Material.MACE, win.get(i - 1).slots().get(13));
                    if (i < impact) {
                        assertEquals(Material.MACE, frame.slots().get(22));
                        assertEquals(Cue.REBOUND, win.get(i + 1).cue());
                        assertEquals(ore, win.get(i + 1).slots().get(22));
                        assertEquals(hits.size() == 3 ? Cue.THUD : Cue.STRIKE, frame.cue());
                        assertFalse(frame.glint());
                    }
                }
                tick += frame.ticks();
            }
            assertEquals(step >= 10 ? List.of(17, 31, 51, 73) : List.of(17, 31, 51), hits);
            assertEquals(Cue.WIN_HIT, win.get(impact).cue());
            assertEquals(Cue.BREAK_HIT, loss.get(impact).cue());
            assertTrue(win.get(impact).glint());
            assertTrue(loss.get(impact).glint());
            assertEquals(target, win.get(impact).center());
            assertEquals(Material.FLINT, loss.get(impact).center());
            assertEquals(2, win.get(impact).ticks());
            assertEquals(Cue.WIN, win.getLast().cue());
            assertEquals(target, win.getLast().center());
            assertTrue(win.getLast().glint());
            assertEquals(Cue.BREAK, loss.getLast().cue());
            assertEquals(step + 1, loss.getLast().amount());
            assertFalse(loss.getLast().glint());
        }
    }

    @Test
    void stageTracksHeadingWithoutTiltingTheAnvilOrMovingThePlayer() {
        var feet = new Location(null, 40, 65, -23, 90, -65);
        for (int yaw = -180; yaw <= 180; yaw += 45) {
            var focus = ForgeStage.target(feet, yaw, 2.3);
            var delta = focus.toVector().subtract(feet.toVector());
            assertEquals(1.32, delta.getY(), .0001);
            assertEquals(0, focus.getPitch());
            assertEquals(2.3, delta.setY(0).dot(focus.getDirection()), .0001);
        }
        assertEquals(new Location(null, 40, 65, -23, 90, -65), feet);
    }

    @Test
    void stageLeavesTimeToReadResultOnToolsAndOre() {
        for (var tool : List.of(Material.FISHING_ROD, Material.STICK, Material.COBBLESTONE)) {
            for (int level : List.of(0, 5, 10)) {
                var frames = ForgeScene.hammer(level, tool, tool, true);
                assertEquals(tool, frames.getFirst().center());
                assertEquals(tool, frames.getLast().center());
                assertEquals(level >= 10 ? 97 : 75, frames.stream().mapToInt(Frame::ticks).sum());
                assertTrue(frames.getLast().ticks() >= 12);
            }
        }
    }

    @Test
    void quenchEndsInTheChosenAction() {
        checkFrames(ForgeScene.load());
        var keep = ForgeScene.quench(Material.EMERALD, true);
        var crush = ForgeScene.quench(Material.EMERALD, false);
        checkFrames(keep);
        checkFrames(crush);
        assertEquals(
                List.of(Cue.POUR, Cue.SPLASH, Cue.STEAM, Cue.KEEP),
                keep.stream().map(Frame::cue).toList());
        assertEquals(Material.EMERALD, keep.getLast().center());
        assertEquals(keep.subList(0, 3), crush.subList(0, 3));
        assertEquals(ForgeScene.crush(Material.EMERALD), crush.subList(3, crush.size()));
        assertEquals(Cue.POWDER, crush.getLast().cue());
    }

    @Test
    void gripStaysFixedAndHammerFaceLandsOnOre() {
        for (int angle : List.of(0, 10, 20, 26, 36, 44, 57, 68)) {
            var pose = ForgeStage.swingPose(true, angle);
            var grip =
                    new org.joml.Vector3f(0, 0, -5f / 16)
                            .mul(pose.getScale())
                            .rotate(pose.getLeftRotation())
                            .add(pose.getTranslation());
            assertEquals(-.6525, grip.x, .0001);
            assertEquals(.50, grip.y, .0001);
            if (angle == 0) {
                var head =
                        new org.joml.Vector3f(0, -3.3f / 16, 3.7f / 16)
                                .mul(pose.getScale())
                                .rotate(pose.getLeftRotation())
                                .add(pose.getTranslation());
                assertEquals(0, head.x, .0001);
                assertEquals(.2525, head.y, .0001);
            }
        }
    }

    private static void checkFrames(List<Frame> frames) {
        for (var frame : frames) {
            assertTrue(frame.ticks() > 0);
            var slots = frame.slots();
            assertEquals(frame.center(), slots.get(22));
            assertTrue(slots.keySet().stream().allMatch(slot -> slot >= 0 && slot < 45));
        }
    }
}
