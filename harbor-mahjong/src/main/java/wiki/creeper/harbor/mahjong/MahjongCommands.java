package wiki.creeper.harbor.mahjong;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;

/** /마작 (solo, 방만들기, 참가 <코드>, 나가기) and /harbor mahjong list|stop. */
final class MahjongCommands {

    static final String PERM_PLAYER = "harbor.mahjong";

    private final Tables tables;
    private final MessageService msg;

    MahjongCommands(Tables tables, MessageService msg) {
        this.tables = tables;
        this.msg = msg;
    }

    void register(Commands commands) {
        LiteralCommandNode<CommandSourceStack> root =
                Commands.literal("마작")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission(PERM_PLAYER))
                        .executes(ctx -> run(ctx, (t, p) -> t.solo(p)))
                        .then(Commands.literal("방만들기").executes(ctx -> run(ctx, Tables::create)))
                        .then(
                                Commands.literal("참가")
                                        .then(
                                                Commands.argument("code", StringArgumentType.word())
                                                        .executes(
                                                                ctx ->
                                                                        run(
                                                                                ctx,
                                                                                (t, p) ->
                                                                                        t.join(
                                                                                                p,
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                ctx,
                                                                                                                "code"))))))
                        .then(
                                Commands.literal("나가기")
                                        .executes(ctx -> run(ctx, (t, p) -> t.leave(p, true))))
                        .build();
        commands.register(root, "마작 (혼자: /마작, 친구와: /마작 방만들기 · /마작 참가 <코드>)", List.of("mahjong"));
    }

    private int run(CommandContext<CommandSourceStack> ctx, BiConsumer<Tables, Player> action) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            action.accept(tables, p);
        }
        return 1;
    }

    /** /harbor mahjong … (harbor.admin.mahjong is applied by Core). */
    LiteralArgumentBuilder<CommandSourceStack> admin() {
        return Commands.literal("mahjong")
                .then(
                        Commands.literal("list")
                                .executes(
                                        ctx -> {
                                            List<String> lines = tables.describe();
                                            var sender = ctx.getSource().getSender();
                                            if (lines.isEmpty()) {
                                                msg.send(sender, "mahjong.admin.none");
                                            }
                                            for (String line : lines) {
                                                msg.send(
                                                        sender,
                                                        "mahjong.admin.line",
                                                        Placeholder.unparsed("info", line));
                                            }
                                            return 1;
                                        }))
                .then(
                        Commands.literal("stop")
                                .then(
                                        Commands.argument("id", IntegerArgumentType.integer(1))
                                                .executes(
                                                        ctx -> {
                                                            int id =
                                                                    IntegerArgumentType.getInteger(
                                                                            ctx, "id");
                                                            msg.send(
                                                                    ctx.getSource().getSender(),
                                                                    tables.stop(id)
                                                                            ? "mahjong.admin.stopped"
                                                                            : "mahjong.admin.missing",
                                                                    Placeholder.unparsed(
                                                                            "id",
                                                                            Integer.toString(id)));
                                                            return 1;
                                                        })));
    }
}
