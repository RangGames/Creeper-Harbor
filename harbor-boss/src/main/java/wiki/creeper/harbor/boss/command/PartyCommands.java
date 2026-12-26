package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Optional;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.core.api.PartyRoles;

/** Role arguments for the encounter command. Party management lives in Core. */
final class PartyCommands {
    private PartyCommands() {}

    static RequiredArgumentBuilder<CommandSourceStack, String> roleArg() {
        return Commands.argument("role", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            for (BossRole r : BossRole.values()) {
                                String prefix = b.getRemainingLowerCase();
                                String label = PartyRoles.label(r.partyRole());
                                if (label.startsWith(prefix)) b.suggest(label);
                                if (!prefix.isEmpty() && r.key().startsWith(prefix))
                                    b.suggest(r.key());
                            }
                            return b.buildFuture();
                        });
    }

    static Optional<BossRole> role(CommandContext<CommandSourceStack> ctx) {
        return PartyRoles.parse(StringArgumentType.getString(ctx, "role").strip())
                .flatMap(BossRole::fromPartyRole);
    }
}
