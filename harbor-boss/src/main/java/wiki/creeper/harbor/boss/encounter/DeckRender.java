package wiki.creeper.harbor.boss.encounter;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import wiki.creeper.harbor.boss.content.BossDef;

/** Separates the visual entity origins from the deck physics without changing the rendered ship. */
record DeckRender(int offset, int phase) {
    static final DeckRender CENTERED = new DeckRender(0, 0);

    static DeckRender forEncounter(Encounter e) {
        return e.def.arena().mode() == BossDef.ArenaMode.INSTANCE
                        && "harbor_instance".equals(e.world.getName())
                        && !e.catfish.enabled()
                ? raid(e.slot)
                : CENTERED;
    }

    static DeckRender raid(int slot) {
        // Move the 1,434 zero-sized origins out of the section scanned by the 102 floor
        // colliders. The new origin is one chunk away on both axes, inside the clear water.
        return new DeckRender(20, slot);
    }

    int width() {
        // Include the original 64-block culling box in every direction.
        return 64 + 2 * offset;
    }

    boolean due(long now, int interval) {
        // Update one arena per tick at the default four-tick interpolation interval.
        return (now + phase) % interval == 0;
    }

    Vector3f position(Quaternionf rotation, double heave, double x, double y, double z) {
        // Cancel the offset in world coordinates, after rotating the local corner.
        return rotation.transform(new Vector3f((float) x, (float) y, (float) z))
                .add(-offset, (float) heave, -offset);
    }
}
