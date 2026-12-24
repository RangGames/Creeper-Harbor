package wiki.creeper.harbor.proxy;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Keep the shared root on Paper. Only the proxy branch is executed by Velocity. */
final class ProxyAdminRoute {
    private static final Pattern PREFIX = Pattern.compile("(?i)^harbor +admin +proxy(?: +|$)");
    private static final Pattern OLD = Pattern.compile("(?i)^hp(?: +|$)");

    static @Nullable String route(String input) {
        var match = PREFIX.matcher(input);
        return match.find() ? "hp " + input.substring(match.end()) : null;
    }

    @Subscribe
    public void execute(CommandExecuteEvent event) {
        var result = event.getResult();
        if (!result.isAllowed() || result.isForwardToServer()) return;
        String input = result.getCommand().orElse(event.getCommand());
        String routed = route(input);
        if (routed != null || OLD.matcher(input).find()) {
            if (routed == null || !ProxyPerms.anyAdmin(event.getCommandSource())) {
                event.setResult(CommandExecuteEvent.CommandResult.denied());
                return;
            }
            event.setResult(CommandExecuteEvent.CommandResult.command(routed));
        }
    }

    @Subscribe
    public void commands(PlayerAvailableCommandsEvent event) {
        move(event.getRootNode());
    }

    // Reuse Velocity's permission-filtered tree without displacing Paper subcommands.
    static <S> void move(CommandNode<S> root) {
        var hp = root.getChild("hp");
        if (hp == null) return;
        var admin = child(child(root, "harbor"), "admin");
        var proxy = child(admin, "proxy");
        hp.getChildren().forEach(proxy::addChild);
        root.removeChildByName("hp");
    }

    private static <S> CommandNode<S> child(CommandNode<S> parent, String name) {
        var node = parent.getChild(name);
        if (node == null) {
            node = LiteralArgumentBuilder.<S>literal(name).build();
            parent.addChild(node);
        }
        return node;
    }
}
