package wiki.creeper.harbor.npc.cutscene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.npc.content.CutsceneDef;
import wiki.creeper.harbor.npc.content.Spot;
import wiki.creeper.harbor.npc.cutscene.SceneChunks.Cell;
import wiki.creeper.harbor.npc.logic.CameraPlan;

class SceneChunksTest {
    private static CutsceneDef.CameraKey at(int tick, double x, double z) {
        return new CutsceneDef.CameraKey(tick, new Spot("harbor_main", x, 32, z, 0, 0));
    }

    @Test
    void longShotPreparesIntermediateMovesAndTheRemoteCastOnlyOnce() {
        var world = UUID.randomUUID();
        var moves = CameraPlan.plan(List.of(at(0, 0, -.01), at(100, 50, -.01)), 40);
        var actor =
                new CutsceneDef.Actor(
                        "viewer",
                        null,
                        null,
                        null,
                        null,
                        List.of(at(0, 0, -.01), at(3, -16.01, -16)),
                        true);
        assertEquals(
                Set.of(
                        new Cell(world, 0, -1),
                        new Cell(world, 1, -1),
                        new Cell(world, 2, -1),
                        new Cell(world, 3, -1),
                        new Cell(world, -2, -1)),
                Cell.destinations(world, moves, List.of(actor)));
    }

    @Test
    void hardCutPinsBothEndsWithoutLoadingTheGapOrSharingAcrossWorlds() {
        var world = UUID.randomUUID();
        var moves = CameraPlan.plan(List.of(at(0, -1920, 1920), at(1, -100, -41)), 40);
        var cells = Cell.destinations(world, moves, List.of());
        assertEquals(Set.of(new Cell(world, -120, 120), new Cell(world, -7, -3)), cells);
        assertNotEquals(cells, Cell.destinations(UUID.randomUUID(), moves, List.of()));
    }
}
