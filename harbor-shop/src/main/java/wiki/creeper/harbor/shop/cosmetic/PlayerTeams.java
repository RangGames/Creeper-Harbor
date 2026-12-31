package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Team;
import org.bukkit.scoreboard.Team.Option;
import org.bukkit.scoreboard.Team.OptionStatus;
import wiki.creeper.harbor.shop.util.Locs;
import wiki.creeper.harbor.world.api.HousingService;

/** Collision and vanilla name visibility share the player's single scoreboard team. */
final class PlayerTeams {
    private static final String PUBLIC = "harbor_nametag";
    private static final String DOCK = "harbor_dock";
    private final Map<String, OptionStatus> collisions = new HashMap<>();
    private final Map<String, OptionStatus> visibility = new HashMap<>();

    static String target(String current, boolean dock) {
        if (!current.isEmpty() && !current.equals(PUBLIC) && !current.equals(DOCK)) return current;
        return dock ? DOCK : PUBLIC;
    }

    static boolean allowed(String server, boolean inside) {
        return server.equals("island") && inside;
    }

    // Keep optional World classes out of the Lobby and Instance class loading path.
    private static final class Docks {
        static boolean contains(Player player) {
            var housing = Bukkit.getServicesManager().load(HousingService.class);
            return housing != null && housing.inLoadedDock(Locs.of(player));
        }
    }

    void refresh(String server, boolean hide) {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        boolean island =
                server.equals("island")
                        && Bukkit.getPluginManager().isPluginEnabled("Harbor-World");
        Map<String, Boolean> rules = new HashMap<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean dock = allowed(server, island && Docks.contains(player));
            Team current = board.getEntityTeam(player);
            String name = target(current == null ? "" : current.getName(), dock);
            if (current == null || !current.getName().equals(name)) {
                Team next = board.getTeam(name);
                if (next == null) next = board.registerNewTeam(name);
                next.addEntry(player.getName());
            }
            // A shared external team must never enable pushing outside a dock.
            rules.merge(name, dock, Boolean::logicalAnd);
        }
        if (!hide) restore(visibility, Option.NAME_TAG_VISIBILITY);
        rules.forEach(
                (name, dock) -> {
                    Team team = board.getTeam(name);
                    if (team == null) return;
                    apply(
                            team,
                            Option.COLLISION_RULE,
                            dock ? OptionStatus.ALWAYS : OptionStatus.NEVER,
                            collisions);
                    if (hide)
                        apply(team, Option.NAME_TAG_VISIBILITY, OptionStatus.NEVER, visibility);
                });
    }

    private static void apply(
            Team team, Option key, OptionStatus value, Map<String, OptionStatus> saved) {
        var previous = team.getOption(key);
        if (previous != value) {
            saved.putIfAbsent(team.getName(), previous);
            team.setOption(key, value);
        }
    }

    private static void restore(Map<String, OptionStatus> saved, Option key) {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        saved.forEach(
                (name, value) -> {
                    Team team = board.getTeam(name);
                    if (team != null) team.setOption(key, value);
                });
        saved.clear();
    }

    void stop() {
        restore(visibility, Option.NAME_TAG_VISIBILITY);
        restore(collisions, Option.COLLISION_RULE);
        for (String name : java.util.List.of(PUBLIC, DOCK)) {
            Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(name);
            if (team != null) team.unregister();
        }
    }
}
