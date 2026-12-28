package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Optional;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.common.id.HarborId;

/** Player names may include spaces. Admin arguments must leave room for the target selector. */
record BossArguments(EncounterManager encounters) {
    RequiredArgumentBuilder<CommandSourceStack, String> playerBoss(boolean recordsTab) {
        return Commands.argument("보스명", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            for (BossDef d : encounters.definitions()) {
                                EntryNames.suggest(b, d.id().id(), d.name(), recordsTab);
                            }
                            return b.buildFuture();
                        });
    }

    Optional<BossDef> byName(String input) {
        return encounters.definitions().stream()
                .filter(d -> EntryNames.matches(input, d.id().id(), d.name()))
                .findFirst();
    }

    RequiredArgumentBuilder<CommandSourceStack, String> bossArg() {
        return Commands.argument("boss", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            for (BossDef d : encounters.definitions()) {
                                b.suggest(d.id().id().name());
                            }
                            return b.buildFuture();
                        });
    }

    /** Accepts a boss name (swamp_catfish), boss/swamp_catfish and harbor:boss/swamp_catfish. */
    Optional<BossDef> boss(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "boss");
        try {
            HarborId id = HarborId.parse(raw.contains("/") ? raw : BossId.PREFIX + raw);
            return encounters.definition(new BossId(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
