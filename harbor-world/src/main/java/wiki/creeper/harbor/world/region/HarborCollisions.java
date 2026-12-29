package wiki.creeper.harbor.world.region;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.scoreboard.Team;
import org.bukkit.scoreboard.Team.OptionStatus;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.WorldKit;

/** Keep CMI's nameplate teams intact and restore their previous rules on departure. */
final class HarborCollisions {
    private static final RegionId HARBOR = RegionId.parse("region/harbor");
    private static final Team.Option RULE = Team.Option.COLLISION_RULE;
    private final Map<String, OptionStatus> changed = new HashMap<>();

    static boolean protectedArea(RegionId id, List<String> areas) {
        return HARBOR.equals(id) && !areas.contains("calm_bay") && !areas.contains("open_sea");
    }

    void refresh(RegionManager regions) {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        Set<String> names = new HashSet<>();
        Set<String> teams = new HashSet<>();
        for (var player : Bukkit.getOnlinePlayers()) {
            var at = WorldKit.loc(player);
            var entry = regions.entryAt(at).orElse(null);
            if (entry == null
                    || !protectedArea(entry.id(), entry.areasAt(at.getX(), at.getY(), at.getZ())))
                continue;
            names.add(player.getName());
            Team team = board.getEntityTeam(player);
            if (team != null) teams.add(team.getName());
        }
        // Never change the rule for a shared team with members outside the harbor.
        teams.removeIf(
                name -> {
                    Team team = board.getTeam(name);
                    return team == null || !names.containsAll(team.getEntries());
                });
        for (String name : Set.copyOf(changed.keySet())) {
            if (!teams.contains(name)) restore(name);
        }
        for (String name : teams) {
            Team team = board.getTeam(name);
            if (team == null) continue;
            var rule = team.getOption(RULE);
            if (rule != OptionStatus.NEVER) {
                changed.put(name, rule);
                team.setOption(RULE, OptionStatus.NEVER);
            }
        }
    }

    void restore() {
        for (String name : Set.copyOf(changed.keySet())) restore(name);
    }

    private void restore(String name) {
        Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(name);
        var old = changed.remove(name);
        if (team != null && old != null && team.getOption(RULE) == OptionStatus.NEVER)
            team.setOption(RULE, old);
    }
}
