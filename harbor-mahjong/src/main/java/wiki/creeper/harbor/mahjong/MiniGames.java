package wiki.creeper.harbor.mahjong;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.Harbor;

/** Group the existing player commands using their registered literals and requirements. */
final class MiniGames {
    private MiniGames() {}

    static void register(
            Commands registry,
            LiteralCommandNode<CommandSourceStack> boutique,
            LiteralCommandNode<CommandSourceStack> tide,
            LiteralCommandNode<CommandSourceStack> rhythm,
            LiteralCommandNode<CommandSourceStack> mahjong,
            LiteralCommandNode<CommandSourceStack> ox,
            LiteralCommandNode<CommandSourceStack> volleyball) {
        var games =
                List.of(
                        named("크리퍼부띠끄", boutique),
                        named("밀물[2048]", tide),
                        rhythm,
                        mahjong,
                        ox,
                        volleyball);
        var root =
                Commands.literal("미니게임")
                        .requires(
                                source ->
                                        source.getExecutor() instanceof Player
                                                && games.stream()
                                                        .anyMatch(game -> game.canUse(source)))
                        .executes(
                                ctx -> {
                                    if (!(ctx.getSource().getExecutor() instanceof Player player))
                                        return 0;
                                    var api = Harbor.api();
                                    var menu = new DialogMenu(api, player).guide(GuideTopic.GAMES);
                                    for (var game : games) {
                                        if (!game.canUse(ctx.getSource())) continue;
                                        // Only registered literals are dispatched, as the viewer
                                        // with live permissions.
                                        String name = game.getLiteral();
                                        menu.add(
                                                Component.text(name),
                                                () -> player.performCommand("미니게임 " + name));
                                    }
                                    var text = api.messages();
                                    menu.add(text.get("dialog_menu.close"), () -> {})
                                            .show(
                                                    text.get("minigame_menu.title"),
                                                    List.of(text.get("minigame_menu.hint")),
                                                    2);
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
