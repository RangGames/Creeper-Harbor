package wiki.creeper.harbor.core.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.HelpBook;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.fx.FxManager;
import wiki.creeper.harbor.core.fx.WelcomeDialog;

/**
 * Player /도움말 command (alias /명령어, proposed). Shows commands in help.yml order, hiding commands
 * missing on this server and commands the player cannot use (Brigadier requires). The player
 * browses a dialog. The server console retains its line-oriented view.
 *
 * <p>First-time players get a one-time welcome message (permanent flag {@value #WELCOMED}; not
 * resent after moving servers).
 */
@SuppressWarnings("UnstableApiUsage")
public final class HelpCommand implements Listener {

    static final String WELCOMED = "help/welcomed";

    /**
     * Slightly delayed so it is not buried under other notices right after login (resource pack,
     * join message).
     */
    private static final long WELCOME_DELAY_TICKS = 60;

    private final Plugin plugin;
    private final ContentService content;
    private final MessageService messages;
    private final FlagService flags;
    private final java.util.Map<UUID, UUID> prompts = new java.util.HashMap<>();

    public HelpCommand(
            Plugin plugin, ContentService content, MessageService messages, FlagService flags) {
        this.plugin = plugin;
        this.content = content;
        this.messages = messages;
        this.flags = flags;
    }

    /** Registered in LifecycleEvents.COMMANDS. */
    public void register(Commands commands) {
        commands.register(
                Commands.literal("도움말").executes(this::show).build(),
                "크리퍼 항구 명령어 안내",
                List.of("명령어"));
    }

    private int show(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        CommandNode<CommandSourceStack> root = ctx.getRootNode();
        if (src.getSender() instanceof Player player) {
            new HelpMenu(Harbor.api(), player, src, root).home(0);
            return Command.SINGLE_SUCCESS;
        }
        HelpBook book = content.snapshot().single(HelpBook.TYPE);
        List<Component> lines = new ArrayList<>();
        for (HelpBook.Section section : book.sections()) {
            List<Component> entries = new ArrayList<>();
            for (HelpBook.Entry entry : section.entries()) {
                CommandNode<CommandSourceStack> node = root.getChild(entry.root());
                if (node == null || !node.canUse(src)) {
                    continue;
                }
                entries.add(line(entry));
            }
            if (!entries.isEmpty()) {
                lines.add(
                        messages.get(
                                "help.section",
                                Placeholder.component(
                                        "title",
                                        MiniMessage.miniMessage().deserialize(section.title()))));
                lines.addAll(entries);
            }
        }
        var sender = src.getSender();
        if (lines.isEmpty()) {
            messages.send(sender, "help.empty");
            return Command.SINGLE_SUCCESS;
        }
        messages.send(sender, "help.header");
        lines.forEach(sender::sendMessage);
        messages.send(sender, "help.footer");
        return Command.SINGLE_SUCCESS;
    }

    private Component line(HelpBook.Entry entry) {
        String click = entry.clickText();
        return messages.get(
                        "help.line",
                        Placeholder.unparsed("command", "/" + entry.command()),
                        Placeholder.component(
                                "text",
                                MiniMessage.miniMessage()
                                        .deserialize(ClickHints.template(entry.text()))))
                .clickEvent(
                        entry.run() ? CommandClicks.run(click) : ClickEvent.suggestCommand(click))
                .hoverEvent(
                        HoverEvent.showText(
                                messages.get(
                                        entry.run() ? "help.hover_run" : "help.hover_suggest",
                                        Placeholder.unparsed("command", click.strip()))));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        var player = event.getPlayer();
        if (!flags.hasPlayer(player.getUniqueId(), WELCOMED)) {
            var _ =
                    Bukkit.getScheduler()
                            .runTaskLater(plugin, () -> prompt(player), WELCOME_DELAY_TICKS);
        }
    }

    private void prompt(Player player) {
        var id = player.getUniqueId();
        if (!player.isOnline() || flags.hasPlayer(id, WELCOMED)) return;
        var token = UUID.randomUUID();
        prompts.put(id, token);
        WelcomeDialog.show(player, messages, token);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        prompts.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void choice(PlayerCustomClickEvent event) {
        var key = event.getIdentifier();
        if (!key.namespace().equals("harbor")
                || !key.value().startsWith(WelcomeDialog.PREFIX)
                || !(event.getCommonConnection() instanceof PlayerGameConnection game)) return;
        var player = game.getPlayer();
        var _ = Bukkit.getScheduler().runTask(plugin, () -> select(player, key.value()));
    }

    private void select(Player player, String action) {
        var id = player.getUniqueId();
        var token = prompts.get(id);
        if (!player.isOnline() || token == null || flags.hasPlayer(id, WELCOMED)) return;
        boolean enabled = action.equals(WelcomeDialog.action(token, true));
        if (!enabled && !action.equals(WelcomeDialog.action(token, false))) return;
        prompts.remove(id);
        // Persist the choice before marking the welcome complete. A failed write can be retried.
        var _ =
                WelcomeDialog.choose(id, flags, content.snapshot().single(Balance.TYPE), enabled)
                        .thenCompose(
                                ignored -> {
                                    if (!player.isOnline())
                                        return java.util.concurrent.CompletableFuture
                                                .completedFuture(null);
                                    return flags.setPlayer(id, FlagService.Scope.PERM, WELCOMED);
                                })
                        .handle(
                                (ignored, error) -> {
                                    if (!player.isOnline()) return null;
                                    if (Bukkit.getServicesManager()
                                                    .load(
                                                            wiki.creeper.harbor.core.api.FxService
                                                                    .class)
                                            instanceof FxManager fx) fx.refresh(player);
                                    if (error != null) {
                                        messages.send(player, "fx_settings.save_failed");
                                        prompt(player);
                                    } else {
                                        messages.send(
                                                player,
                                                "help.welcome",
                                                Placeholder.unparsed("player", player.getName()));
                                    }
                                    return null;
                                });
    }
}
