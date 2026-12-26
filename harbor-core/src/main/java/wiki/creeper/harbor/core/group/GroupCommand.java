package wiki.creeper.harbor.core.group;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.bukkit.entity.Player;

/** Common registration for network commands. Keep input with spaces intact for chat and goals. */
public record GroupCommand(
        String name, String permission, String description, List<String> aliases) {
    public void register(
            Commands commands,
            ToIntBiFunction<Player, String> run,
            BiFunction<UUID, String, CompletableFuture<List<String>>> choices) {
        var root =
                Commands.literal(name)
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission(permission));
        root.executes(
                ctx ->
                        run.applyAsInt(
                                (Player) Objects.requireNonNull(ctx.getSource().getExecutor()),
                                ""));
        var args = Commands.argument("작업", StringArgumentType.greedyString());
        args.suggests(
                (ctx, b) -> {
                    if (!(ctx.getSource().getExecutor() instanceof Player player))
                        return b.buildFuture();
                    return choices.apply(player.getUniqueId(), b.getRemaining())
                            .thenApply(list -> complete(b, list));
                });
        args.executes(
                ctx ->
                        run.applyAsInt(
                                (Player) Objects.requireNonNull(ctx.getSource().getExecutor()),
                                StringArgumentType.getString(ctx, "작업")));
        commands.register(root.then(args).build(), description, aliases);
    }

    static Suggestions complete(SuggestionsBuilder b, List<String> choices) {
        String text = b.getRemaining();
        // The board goal "해상 보스" is a single choice even after its first space.
        int start =
                choices.stream().anyMatch(v -> v.contains(" "))
                        ? text.indexOf(' ') + 1
                        : text.lastIndexOf(' ') + 1;
        while (start < text.length() && text.charAt(start) == ' ') start++;
        var at = b.createOffset(b.getStart() + start);
        String prefix = at.getRemainingLowerCase();
        choices.stream()
                .filter(v -> v.toLowerCase(Locale.ROOT).startsWith(prefix))
                .distinct()
                .limit(60)
                .forEach(at::suggest);
        return at.build();
    }
}
