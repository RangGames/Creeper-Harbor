package wiki.creeper.harbor.proxy;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.Optional;
import java.util.UUID;

/** Network whispers. Showing usage must not change either player's last conversation. */
record ChatCommands(ProxyServer proxy, ChatRelay chat, ProxyText text) {
    private int usage(CommandSource source, String key) {
        source.sendMessage(text.get(key));
        return Command.SINGLE_SUCCESS;
    }

    LiteralArgumentBuilder<CommandSource> whisper() {
        return BrigadierCommand.literalArgumentBuilder("귓")
                .requires(src -> src instanceof Player)
                .executes(ctx -> usage(ctx.getSource(), "chat.whisper_usage"))
                .then(
                        BrigadierCommand.requiredArgumentBuilder(
                                        "target", StringArgumentType.word())
                                .suggests(
                                        (ctx, builder) -> {
                                            proxy.getAllPlayers()
                                                    .forEach(p -> builder.suggest(p.getUsername()));
                                            return builder.buildFuture();
                                        })
                                .executes(ctx -> usage(ctx.getSource(), "chat.whisper_usage"))
                                .then(
                                        BrigadierCommand.requiredArgumentBuilder(
                                                        "message",
                                                        StringArgumentType.greedyString())
                                                .executes(
                                                        ctx -> {
                                                            Player from = (Player) ctx.getSource();
                                                            String target =
                                                                    StringArgumentType.getString(
                                                                            ctx, "target");
                                                            String message =
                                                                    StringArgumentType.getString(
                                                                            ctx, "message");
                                                            Optional<Player> to =
                                                                    proxy.getPlayer(target);
                                                            if (to.isEmpty()) {
                                                                chat.missingWhisper(
                                                                        from, target, message);
                                                                return 0;
                                                            }
                                                            chat.whisper(
                                                                    from,
                                                                    to.get().getUniqueId(),
                                                                    message);
                                                            return Command.SINGLE_SUCCESS;
                                                        })));
    }

    LiteralArgumentBuilder<CommandSource> reply() {
        return BrigadierCommand.literalArgumentBuilder("답장")
                .requires(src -> src instanceof Player)
                .executes(ctx -> usage(ctx.getSource(), "chat.reply_usage"))
                .then(
                        BrigadierCommand.requiredArgumentBuilder(
                                        "message", StringArgumentType.greedyString())
                                .executes(
                                        ctx -> {
                                            Player from = (Player) ctx.getSource();
                                            Optional<UUID> partner =
                                                    chat.lastPartner(from.getUniqueId());
                                            if (partner.isEmpty()) {
                                                chat.missingWhisper(
                                                        from,
                                                        "-",
                                                        StringArgumentType.getString(
                                                                ctx, "message"));
                                                return 0;
                                            }
                                            chat.whisper(
                                                    from,
                                                    partner.get(),
                                                    StringArgumentType.getString(ctx, "message"));
                                            return Command.SINGLE_SUCCESS;
                                        }));
    }
}
