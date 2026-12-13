package wiki.creeper.harbor.quest.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Map;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.service.AchievementManager;
import wiki.creeper.harbor.quest.service.QuestServices;

/**
 * /harbor quest achievement info|grant|revoke &lt;player&gt; [id] (proposed): checks and fixes a
 * player's achievements.
 */
final class AchievementCommand {

    private AchievementCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build(HarborApi api, QuestServices services) {
        AchievementManager achievements = services.achievements();
        return Commands.literal("achievement")
                .requires(src -> src.getSender().hasPermission("harbor.admin.quest.set"))
                .then(
                        Commands.literal("info")
                                .then(
                                        QuestCommandArgs.target()
                                                .executes(
                                                        ctx -> {
                                                            Player p = QuestCommandArgs.player(ctx);
                                                            Map.Entry<Integer, Integer> s =
                                                                    achievements.summary(p);
                                                            api.messages()
                                                                    .send(
                                                                            ctx.getSource()
                                                                                    .getSender(),
                                                                            "quest.achievement.admin_info",
                                                                            Placeholder.unparsed(
                                                                                    "player",
                                                                                    p.getName()),
                                                                            Placeholder.unparsed(
                                                                                    "done",
                                                                                    String.valueOf(
                                                                                            s
                                                                                                    .getKey())),
                                                                            Placeholder.unparsed(
                                                                                    "total",
                                                                                    String.valueOf(
                                                                                            s
                                                                                                    .getValue())));
                                                            return Command.SINGLE_SUCCESS;
                                                        })))
                .then(change(api, achievements, "grant", true))
                .then(change(api, achievements, "revoke", false));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> change(
            HarborApi api, AchievementManager achievements, String name, boolean grant) {
        return Commands.literal(name)
                .then(
                        QuestCommandArgs.target()
                                .then(
                                        Commands.argument("id", StringArgumentType.word())
                                                .suggests(
                                                        (c, b) -> {
                                                            achievements.ids().forEach(b::suggest);
                                                            return b.buildFuture();
                                                        })
                                                .executes(
                                                        ctx ->
                                                                run(
                                                                        api,
                                                                        achievements,
                                                                        ctx,
                                                                        grant))));
    }

    private static int run(
            HarborApi api,
            AchievementManager achievements,
            CommandContext<CommandSourceStack> ctx,
            boolean grant)
            throws CommandSyntaxException {
        Player p = QuestCommandArgs.player(ctx);
        String id = StringArgumentType.getString(ctx, "id");
        boolean ok = grant ? achievements.grant(p, id) : achievements.revoke(p, id);
        api.messages()
                .send(
                        ctx.getSource().getSender(),
                        ok ? "quest.admin.done" : "quest.achievement.admin_failed",
                        Placeholder.unparsed("id", id));
        return ok ? Command.SINGLE_SUCCESS : 0;
    }
}
