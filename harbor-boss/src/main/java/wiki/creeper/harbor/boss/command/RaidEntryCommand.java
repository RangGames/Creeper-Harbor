package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.instance.InstanceManager;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.core.api.HarborApi;

/** Player-facing raid entry. Field, story and palace bosses have different entry points. */
record RaidEntryCommand(HarborApi api, EncounterManager encounters, InstanceManager instances) {
    private static final BossId LORD = BossId.parse("boss/trench_lord_raid");

    RequiredArgumentBuilder<CommandSourceStack, String> argument() {
        return Commands.argument("boss", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            for (BossDef def : encounters.definitions()) {
                                if (def.arena().mode() != BossDef.ArenaMode.INSTANCE) continue;
                                b.suggest(def.id().id().name());
                                b.suggest(EntryNames.plain(def.name()));
                            }
                            return b.buildFuture();
                        });
    }

    int show(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player player)) return 0;
        var raid =
                encounters
                        .definition(LORD)
                        .filter(d -> d.arena().mode() == BossDef.ArenaMode.INSTANCE);
        var messages = api.messages();
        if (raid.isEmpty()) {
            messages.send(player, "boss.cmd.unknown_boss");
            return 0;
        }
        var balance = encounters.balance().balance();
        var party = raid.get().party();
        api.dialogs()
                .confirm(
                        player,
                        messages.get("dungeon.guide.raid_title"),
                        List.of(
                                messages.get(
                                        "dungeon.guide.raid_party",
                                        Placeholder.unparsed("min", String.valueOf(party.min())),
                                        Placeholder.unparsed("max", String.valueOf(party.max())),
                                        Placeholder.unparsed(
                                                "week",
                                                String.valueOf(
                                                        balance.integer(
                                                                "boss.instance.min_week", 4))),
                                        Placeholder.unparsed(
                                                "level",
                                                String.valueOf(
                                                        balance.integer(
                                                                "boss.instance.min_level", 50)))),
                                messages.get("dungeon.guide.raid_requirements")),
                        messages.get("dungeon.guide.raid_start"),
                        messages.get("dungeon.guide.raid_back"),
                        start -> {
                            if (!player.isOnline() || api.players().frozen(player.getUniqueId()))
                                return;
                            String permission = start ? "harbor.boss" : "harbor.dungeon";
                            if (!player.hasPermission(permission)) {
                                messages.send(player, "dungeon.guide.denied");
                                return;
                            }
                            player.performCommand(start ? "보스 입장 " + LORD.id().name() : "던전");
                        });
        return Command.SINGLE_SUCCESS;
    }

    int enter(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player player)) return 0;
        String raw = StringArgumentType.getString(ctx, "boss");
        var match =
                encounters.definitions().stream()
                        .filter(d -> EntryNames.matches(raw, d.id().id(), d.name()))
                        .findFirst();
        if (match.isEmpty()) {
            api.messages().send(player, "boss.cmd.unknown_boss");
            return 0;
        }
        var def = match.get();
        if (def.arena().mode() != BossDef.ArenaMode.INSTANCE) {
            api.messages()
                    .send(
                            player,
                            def.arena().mode() == BossDef.ArenaMode.DUNGEON
                                    ? "boss.instance.dungeon_boss"
                                    : "boss.instance.not_raid");
            return 0;
        }
        var result = instances.requestEntry(player, def.id());
        if (result != InstanceManager.EnterResult.REQUESTED) {
            api.messages().send(player, "boss.instance." + result.name().toLowerCase(Locale.ROOT));
            return 0;
        }
        return Command.SINGLE_SUCCESS;
    }
}
