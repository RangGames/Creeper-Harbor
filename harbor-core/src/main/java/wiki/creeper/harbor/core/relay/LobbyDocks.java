package wiki.creeper.harbor.core.relay;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.core.group.NetworkRoster;

/** Lobby owns only the parser. Island still authorizes and runs each action. */
public record LobbyDocks(CommandRelay relay, Database database, NetworkRoster roster) {
    public void register(Commands commands) {
        var tree =
                new DockTree<CommandSourceStack>(
                        ctx -> {
                            if (!(ctx.getSource().getExecutor() instanceof Player player)) return 0;
                            String[] parts = ctx.getInput().strip().split(" +", 2);
                            return relay.fromLobbyToDock(
                                            player, parts.length == 1 ? "부두" : "부두 " + parts[1])
                                    ? 1
                                    : 0;
                        },
                        (ctx, b) ->
                                ctx.getSource().getExecutor() instanceof Player p
                                        ? owners(p.getUniqueId(), b)
                                        : b.buildFuture(),
                        (ctx, b) -> {
                            if (ctx.getSource().getExecutor() instanceof Player p) {
                                roster.online().stream()
                                        .filter(ref -> !ref.uuid().equals(p.getUniqueId()))
                                        .map(ref -> ref.name())
                                        .filter(
                                                name ->
                                                        name.toLowerCase(Locale.ROOT)
                                                                .startsWith(
                                                                        b.getRemainingLowerCase()))
                                        .sorted(String.CASE_INSENSITIVE_ORDER)
                                        .limit(60)
                                        .forEach(b::suggest);
                            }
                            return b.buildFuture();
                        });
        commands.register(
                tree.root().requires(s -> s.getSender() instanceof Player).build(),
                "나의 항구",
                List.of("섬", "나의항구", "항구"));
    }

    private CompletableFuture<Suggestions> owners(UUID viewer, SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        if (!prefix.matches("[a-z0-9_]{0,16}")) return builder.buildFuture();
        return database.async(
                        c -> {
                            try (var ps =
                                    c.prepareStatement(
                                            """
                    SELECT u.name FROM housing_plot p JOIN players u ON u.uuid=p.owner
                    LEFT JOIN housing_member m ON m.plot_id=p.plot_id AND m.uuid=?
                    LEFT JOIN housing_ban b ON b.plot_id=p.plot_id AND b.uuid=?
                    WHERE p.owner<>? AND b.uuid IS NULL AND p.theme<>'default'
                      AND (p.visit_policy='PUBLIC' OR (p.visit_policy='MEMBERS' AND m.uuid IS NOT NULL))
                      AND LOWER(u.name) LIKE ? ESCAPE '!'
                    ORDER BY u.name LIMIT 60
                    """)) {
                                for (int i = 1; i <= 3; i++) ps.setObject(i, viewer);
                                ps.setString(4, prefix.replace("_", "!_") + "%");
                                try (var rs = ps.executeQuery()) {
                                    while (rs.next()) builder.suggest(rs.getString(1));
                                }
                                return builder.build();
                            }
                        })
                .exceptionally(error -> builder.build());
    }
}
