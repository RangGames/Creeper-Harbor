package wiki.creeper.harbor.quest.ui;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.kyori.adventure.key.Key;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestServices;

/** Shared quest and target player arguments for the quest commands. */
final class QuestCommandArgs {

    private final HarborApi api;
    private final QuestServices services;

    QuestCommandArgs(HarborApi api, QuestServices services) {
        this.api = api;
        this.services = services;
    }

    private QuestEngine engine() {
        return services.engine();
    }

    RequiredArgumentBuilder<CommandSourceStack, Key> adminQuestArgument() {
        return Commands.argument("quest", ArgumentTypes.key())
                .suggests(
                        (ctx, b) -> {
                            engine().defs().forEach(d -> b.suggest(d.id().toString()));
                            return b.buildFuture();
                        });
    }

    RequiredArgumentBuilder<CommandSourceStack, String> activeArgument() {
        return Commands.argument("quest", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            if (ctx.getSource().getExecutor() instanceof Player player) {
                                for (String title : active(player).keySet()) {
                                    if (title.startsWith(b.getRemaining())) b.suggest(title);
                                }
                            }
                            return b.buildFuture();
                        });
    }

    private Map<String, QuestId> active(Player player) {
        var names = new TreeMap<QuestId, String>(Comparator.comparing(QuestId::toString));
        api.players()
                .get(player.getUniqueId())
                .ifPresent(
                        hp ->
                                engine().open(hp)
                                        .forEach(
                                                e ->
                                                        names.put(
                                                                e.getKey().id(),
                                                                e.getKey().name())));
        return labels(names);
    }

    static Map<String, QuestId> labels(Map<QuestId, String> names) {
        var labels = new LinkedHashMap<String, QuestId>();
        for (var entry : names.entrySet()) {
            String title = entry.getValue();
            if (Collections.frequency(names.values(), title) > 1) {
                int i = 1;
                String candidate;
                do {
                    candidate = title + " (" + i++ + ")";
                } while (names.containsValue(candidate) || labels.containsKey(candidate));
                title = candidate;
            }
            labels.put(title, entry.getKey());
        }
        return labels;
    }

    Optional<QuestDef> activeQuest(CommandContext<CommandSourceStack> ctx, Player player) {
        String input = ctx.getArgument("quest", String.class).strip();
        QuestId selected = active(player).get(input);
        if (selected != null) return engine().def(selected);
        // Existing command links and macros may still supply a namespaced key.
        return HarborId.tryParse(
                        input.startsWith("minecraft:")
                                ? input.substring("minecraft:".length())
                                : input)
                .filter(id -> id.hasPrefix(QuestId.PREFIX))
                .map(QuestId::new)
                .flatMap(engine()::def);
    }

    Optional<QuestDef> quest(CommandContext<CommandSourceStack> ctx) {
        return engine().def(rawQuest(ctx));
    }

    static QuestId rawQuest(CommandContext<CommandSourceStack> ctx) {
        Key key = ctx.getArgument("quest", Key.class);
        String namespace =
                key.namespace().equals(Key.MINECRAFT_NAMESPACE)
                        ? HarborId.DEFAULT_NAMESPACE
                        : key.namespace();
        try {
            HarborId id = new HarborId(namespace, key.value());
            return id.hasPrefix(QuestId.PREFIX)
                    ? new QuestId(id)
                    : new QuestId(HarborId.parse("quest/invalid"));
        } catch (IllegalArgumentException e) {
            return new QuestId(HarborId.parse("quest/invalid"));
        }
    }

    static RequiredArgumentBuilder<CommandSourceStack, PlayerSelectorArgumentResolver> target() {
        return Commands.argument("target", ArgumentTypes.player());
    }

    static Player player(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                .resolve(ctx.getSource())
                .getFirst();
    }
}
