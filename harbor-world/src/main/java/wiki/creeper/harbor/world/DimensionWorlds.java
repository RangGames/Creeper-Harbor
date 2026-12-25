package wiki.creeper.harbor.world;

import java.util.Locale;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;

/**
 * Loads optional worlds declared in world.dimensions on their configured server. All seven sailing
 * regions share the main ocean and need no extra world.
 */
final class DimensionWorlds {

    private DimensionWorlds() {}

    /** Main thread, at enable (before regions start). */
    static void ensure(WorldKit kit) {
        Balance b = kit.balance().b();
        String here = kit.api().infra().serverId();
        boolean main = kit.api().infra().role() == ServerRole.MAIN;
        for (String name : b.keys("world.dimensions")) {
            String path = "world.dimensions." + name;
            String server = b.string(path + ".server").orElse("");
            if (server.isBlank() ? !main : !server.equals(here)) {
                continue;
            }
            if (kit.bukkitWorld(name) != null) {
                continue;
            }
            String env = b.string(path + ".environment").orElse("normal").toLowerCase(Locale.ROOT);
            World.Environment environment =
                    switch (env) {
                        case "nether" -> World.Environment.NETHER;
                        case "the_end", "end" -> World.Environment.THE_END;
                        default -> World.Environment.NORMAL;
                    };
            World world =
                    new WorldCreator(name)
                            .environment(environment)
                            .generateStructures(b.bool(path + ".structures", false))
                            .createWorld();
            if (world == null) {
                kit.log().error("지역 월드 {}를 만들지 못했습니다", name);
                continue;
            }
            kit.log().info("지역 월드 {}를 불러왔습니다 ({})", name, environment);
        }
    }
}
