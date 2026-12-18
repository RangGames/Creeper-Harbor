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
            assertEquals(win.subList(0, win.size() - 2), loss.subList(0, loss.size() - 2));
            assertEquals(1 + step / 5, win.stream().filter(f -> f.cue() == Cue.STRIKE).count());
            for (int i = 1; i < win.size() - 1; i += 4) {
                assertEquals(Material.MACE, win.get(i).slots().get(4));
                assertEquals(Material.MACE, win.get(i + 1).slots().get(13));
                assertEquals(Material.MACE, win.get(i + 2).slots().get(22));
                assertEquals(ore, win.get(i + 3).slots().get(22));
            }
            assertEquals(Cue.WIN, win.getLast().cue());
            assertEquals(target, win.getLast().center());
            assertTrue(win.getLast().glint());
            assertEquals(Cue.CRACK, loss.get(loss.size() - 2).cue());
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
                assertEquals(
                        32 + 12 * (level / 5), frames.stream().mapToInt(Frame::stageTicks).sum());
                assertTrue(frames.getLast().stageTicks() >= 12);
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

    private static void checkFrames(List<Frame> frames) {
        for (var frame : frames) {
            assertTrue(frame.ticks() > 0);
            var slots = frame.slots();
            assertEquals(frame.center(), slots.get(22));
            assertTrue(slots.keySet().stream().allMatch(slot -> slot >= 0 && slot < 45));
        }
    }
}
