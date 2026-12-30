package wiki.creeper.harbor.core.guide;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.GuideBook;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.ContentGuides;
import wiki.creeper.harbor.core.api.FlagService.Scope;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.event.HarvestCompletedEvent;

/** First use never acquires a dialog ticket or touches a player's current activity. */
@SuppressWarnings("UnstableApiUsage")
public final class GuideService implements ContentGuides, Listener {
    static final String MUTED = "guide/muted";
    private static final String PREFIX = "guide/";
    private final HarborApi api;
    private final Executor main;
    private final Logger log;
    // Keep a failed first visit quiet if the flag cache rolls back. Retry persistence on use.
    private final Map<UUID, Set<GuideTopic>> uncommitted = new HashMap<>();

    public GuideService(HarborApi api, Executor main, Logger log) {
        this.api = api;
        this.main = main;
        this.log = log;
    }

    @Override
    public void used(Player player, GuideTopic topic) {
        if (!player.isOnline()) return;
        var id = player.getUniqueId();
        String flag = "guide/seen/" + topic.id();
        var flags = api.flags();
        if (api.players().frozen(id) || flags.hasPlayer(id, flag)) return;
        try {
            var guide = api.content().snapshot().single(GuideBook.TYPE).find(topic);
            if (guide.isEmpty()) return;
            // FlagManager updates the main-thread cache immediately, including for rapid redraws.
            // A muted first visit still counts so turning hints back on never floods the player.
            var save = flags.setPlayer(id, Scope.PERM, flag);
            var topics = uncommitted.computeIfAbsent(id, _ -> EnumSet.noneOf(GuideTopic.class));
            boolean first = topics.add(topic);
            var _ =
                    save.whenCompleteAsync(
                            (_, error) -> {
                                if (error != null) {
                                    log.warn("Failed to persist first visit for {}", topic, error);
                                } else {
                                    topics.remove(topic);
                                    if (topics.isEmpty()) uncommitted.remove(id, topics);
                                }
                            },
                            main);
            if (first && !flags.hasPlayer(id, MUTED))
                player.sendMessage(hint(api.messages(), guide.get()));
        } catch (RuntimeException error) {
            log.warn("Failed to send first-use guide for {}", topic, error);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        uncommitted.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void gathered(HarvestCompletedEvent event) {
        used(event.getPlayer(), GuideTopic.GATHERING);
    }

    static Component hint(MessageService messages, GuideBook.Entry entry) {
        var name = Placeholder.unparsed("name", entry.name());
        return messages.get("guide_menu.hint", Placeholder.unparsed("first", entry.first()))
                .appendNewline()
                .append(
                        messages.get("guide_menu.link", name)
                                .hoverEvent(messages.get("guide_menu.hover", name))
                                .clickEvent(
                                        ClickEvent.custom(
                                                Key.key("harbor", PREFIX + entry.topic().id()))));
    }

    static Optional<GuideTopic> target(Key key) {
        if (!key.namespace().equals("harbor") || !key.value().startsWith(PREFIX))
            return Optional.empty();
        return GuideTopic.find(key.value().substring(PREFIX.length()));
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        var topic = target(event.getIdentifier());
        if (topic.isEmpty() || !(event.getCommonConnection() instanceof PlayerGameConnection game))
            return;
        var player = game.getPlayer();
        // Links remain useful after a server change. Dispatch only the canonical guide ID,
        // never a command or payload supplied by the client.
        main.execute(
                () -> {
                    if (player.isOnline() && !api.players().frozen(player.getUniqueId()))
                        player.performCommand("가이드 " + topic.get().id());
                });
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("가이드")
                        .executes(ctx -> open(ctx, ""))
                        .then(
                                Commands.argument("query", StringArgumentType.greedyString())
                                        .executes(
                                                ctx ->
                                                        open(
                                                                ctx,
                                                                StringArgumentType.getString(
                                                                        ctx, "query"))))
                        .build(),
                "콘텐츠별 이용 안내와 첫 이용 알림 설정",
                List.of("콘텐츠가이드"));
    }

    private int open(CommandContext<CommandSourceStack> ctx, String query) {
        var source = ctx.getSource();
        if (!(source.getSender() instanceof Player player)) {
            api.messages().send(source.getSender(), "guide_menu.player");
            return 0;
        }
        if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return 0;
        var root = ctx.getRootNode();
        new GuideMenu(api, player, line -> allowed(root, source, line), main).open(query.strip());
        return Command.SINGLE_SUCCESS;
    }

    private static boolean allowed(
            CommandNode<CommandSourceStack> root, CommandSourceStack source, String command) {
        var current = root;
        for (String part : command.split(" ", -1)) {
            var node = current.getChild(part);
            if (node == null || !node.canUse(source)) return false;
            current = node;
        }
        return true;
    }
}
