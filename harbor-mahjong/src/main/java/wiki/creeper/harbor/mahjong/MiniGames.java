package wiki.creeper.harbor.mahjong;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

/** Group the existing player commands without dispatching raw command strings. */
final class MiniGames {
    private MiniGames() {}

    static void register(
            Commands registry,
            LiteralCommandNode<CommandSourceStack> boutique,
            LiteralCommandNode<CommandSourceStack> tide,
            LiteralCommandNode<CommandSourceStack> rhythm,
            LiteralCommandNode<CommandSourceStack> mahjong,
            LiteralCommandNode<CommandSourceStack> ox) {
        var games =
                List.of(named("크리퍼부띠끄", boutique), named("밀물[2048]", tide), rhythm, mahjong, ox);
        var root =
                Commands.literal("미니게임")
                        .requires(
                                source ->
                                        source.getExecutor() instanceof Player
                                                && games.stream()
                                                        .anyMatch(game -> game.canUse(source)))
                        .executes(
                                ctx -> {
                                    for (var game : games) {
                                        if (!game.canUse(ctx.getSource())) continue;
                                        String command = "/미니게임 " + game.getLiteral();
                                        ctx.getSource()
                                                .getSender()
                                                .sendMessage(
                                                        Component.text(command)
                                                                .clickEvent(
                                                                        ClickEvent.runCommand(
                                                                                command)));
                                    }
                                    return 1;
                                });
        for (var game : games) root.then(game);
        root.then(named("OX퀴즈", ox));
        root.then(named("oxquiz", ox));
        root.then(named("2048", tide));
        root.then(named("밀물", tide));
        root.then(named("부띠끄", boutique));
        registry.register(root.build(), "로비 미니게임", List.of());
    }

    // A Brigadier redirect alone does not execute a target with no remaining arguments.
    static <S> LiteralCommandNode<S> named(String name, LiteralCommandNode<S> target) {
        var alias =
                LiteralArgumentBuilder.<S>literal(name)
                        .requires(target.getRequirement())
                        .executes(target.getCommand());
        for (var child : target.getChildren()) alias.then(child);
        return alias.build();
    }
}
