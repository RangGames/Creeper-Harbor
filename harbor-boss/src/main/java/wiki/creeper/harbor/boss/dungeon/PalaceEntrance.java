package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import wiki.creeper.harbor.boss.encounter.BossItems;

/** A non-colliding landmark. Never force-load the trench, replace terrain, or obstruct ships. */
final class PalaceEntrance {
    // The altar coordinates are underwater. Place the marker one block above this sea's surface.
    private static final int SURFACE_Y = 28;
    private final DungeonManager mgr;
    private final List<Entity> visible = new ArrayList<>();

    PalaceEntrance(DungeonManager mgr) {
        this.mgr = mgr;
    }

    void update() {
        var entry = mgr.definition("sunken_palace").map(d -> d.entry()).orElse(null);
        if (entry == null) {
            remove();
            return;
        }
        World w = mgr.items.world(entry.world()).orElse(null);
        if (w == null) {
            remove();
            return;
        }
        Location at = new Location(w, entry.at().x(), SURFACE_Y + 1, entry.at().z());
        if (w.getPlayers().stream().noneMatch(p -> BossItems.loc(p).distanceSquared(at) < 96 * 96)
                || !loaded(at)) {
            remove();
            return;
        }
        if (!visible.isEmpty() && visible.stream().allMatch(Entity::isValid)) return;
        remove();
        display(at, mgr.messages().get("embark.arch"), visible);
    }

    private static boolean loaded(Location at) {
        for (int x = (at.getBlockX() - 6) >> 4; x <= (at.getBlockX() + 6) >> 4; x++)
            for (int z = (at.getBlockZ() - 1) >> 4; z <= (at.getBlockZ() + 1) >> 4; z++)
                if (!at.getWorld().isChunkLoaded(x, z)) return false;
        return true;
    }

    static void display(Location at, net.kyori.adventure.text.Component title, List<Entity> parts) {
        World w = at.getWorld();
        for (var part : PalaceGate.parts()) {
            Location pos = at.clone().add(part.x(), part.y(), part.z());
            parts.add(
                    w.spawn(
                            pos,
                            BlockDisplay.class,
                            d -> {
                                style(d);
                                d.setBlock(Material.valueOf(part.material()).createBlockData());
                                d.setTransformation(
                                        new Transformation(
                                                new Vector3f(),
                                                new Quaternionf(),
                                                new Vector3f(
                                                        part.width(), part.height(), part.depth()),
                                                new Quaternionf()));
                            }));
        }
        parts.add(
                w.spawn(
                        at.clone().add(0.5, 2.8, 0.5),
                        TextDisplay.class,
                        d -> {
                            style(d);
                            d.text(title);
                            d.setBillboard(Display.Billboard.CENTER);
                            d.setShadowed(true);
                            d.setDefaultBackground(false);
                            d.setTransformation(
                                    new Transformation(
                                            new Vector3f(),
                                            new Quaternionf(),
                                            new Vector3f(2f),
                                            new Quaternionf()));
                        }));
    }

    private static void style(Display d) {
        d.setPersistent(false);
        d.setInvulnerable(true);
        d.setGravity(false);
        d.setViewRange(2.0f);
        d.setBrightness(new Display.Brightness(15, 15));
    }

    void remove() {
        visible.forEach(Entity::remove);
        visible.clear();
    }
}
