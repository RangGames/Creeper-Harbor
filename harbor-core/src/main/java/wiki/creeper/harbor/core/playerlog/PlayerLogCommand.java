package wiki.creeper.harbor.core.playerlog;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.admin.AdminLog;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.PlayerService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Player log viewer (permission harbor.admin.log, proposed).
 *
 * <pre>
 * /harbor admin log &lt;player&gt; [category|all] [page]   newest first, 15 per page
 * /harbor admin log near [radius] [hours]              entries around you (who was here, what happened)
 * /harbor admin log find &lt;text&gt;                        text in chat, commands, signs, items (recent days)
 * </pre>
 */
public final class PlayerLogCommand {

    private static final int PAGE = 15;
    private static final int NEAR_SHOWN = 30;
    private static final int FIND_SHOWN = 30;
    static final List<String> CATEGORIES =
            List.of(
                    "session",
                    "chat",
                    "command",
                    "sign",
                    "death",
                    "item",
                    "container",
                    "move",
                    "block",
                    "admin",
                    "economy",
                    "fishing",
                    "quest",
                    "collection",
                    "jobs",
                    "boss",
                    "shop",
                    "season",
                    "npc",
                    "world",
                    "skript");

    private final PlayerLogWriter logs;
    private final PlayerService players;
    private final MessageService messages;
    private final Tasks tasks;
    private final AdminLog adminLog;
    private final DateTimeFormatter time;

    public PlayerLogCommand(
            PlayerLogWriter logs,
            PlayerService players,
            MessageService messages,
            Tasks tasks,
            AdminLog adminLog,
            ZoneId zone) {
        this.logs = logs;
        this.players = players;
        this.messages = messages;
        this.tasks = tasks;
        this.adminLog = adminLog;
        this.time = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(zone);
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("log")
                .then(
                        Commands.literal("near")
                                .executes(ctx -> near(ctx, 8, 24))
                                .then(
                                        Commands.argument(
                                                        "radius",
                                                        IntegerArgumentType.integer(1, 64))
                                                .executes(
                                                        ctx ->
                                                                near(
                                                                        ctx,
                                                                        IntegerArgumentType
                                                                                .getInteger(
                                                                                        ctx,
                                                                                        "radius"),
                                                                        24))
                                                .then(
                                                        Commands.argument(
                                                                        "hours",
                                                                        IntegerArgumentType.integer(
                                                                                1, 24 * 90))
                                                                .executes(
                                                                        ctx ->
                                                                                near(
                                                                                        ctx,
                                                                                        IntegerArgumentType
                                                                                                .getInteger(
                                                                                                        ctx,
                                                                                                        "radius"),
                                                                                        IntegerArgumentType
                                                                                                .getInteger(
                                                                                                        ctx,
                                                                                                        "hours"))))))
                .then(
                        Commands.literal("find")
                                .then(
                                        Commands.argument("text", StringArgumentType.greedyString())
                                                .executes(this::find)))
                .then(
                        Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> player(ctx, "all", 1))
                                .then(
                                        Commands.argument("category", StringArgumentType.word())
                                                .suggests(
                                                        (ctx, b) -> {
                                                            b.suggest("all");
                                                            CATEGORIES.forEach(b::suggest);
                                                            for (var channel :
                                                                    wiki.creeper.harbor.common.chat
                                                                            .ChatChannel.values())
                                                                b.suggest(channel.action());
                                                            return b.buildFuture();
                                                        })
                                                .executes(
                                                        ctx ->
                                                                player(
                                                                        ctx,
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "category"),
                                                                        1))
                                                .then(
                                                        Commands.argument(
                                                                        "page",
                                                                        IntegerArgumentType.integer(
                                                                                1))
                                                                .executes(
                                                                        ctx ->
                                                                                player(
                                                                                        ctx,
                                                                                        StringArgumentType
                                                                                                .getString(
                                                                                                        ctx,
                                                                                                        "category"),
                                                                                        IntegerArgumentType
                                                                                                .getInteger(
                                                                                                        ctx,
                                                                                                        "page"))))));
    }

    private int player(CommandContext<CommandSourceStack> ctx, String categoryArg, int page) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        String category =
                categoryArg.equalsIgnoreCase("all") ? null : categoryArg.toLowerCase(Locale.ROOT);
        var _ =
                players.find(name)
                        .thenAccept(
                                ref -> {
                                    if (ref.isEmpty()) {
                                        messages.send(
                                                sender,
                                                "playerlog.unknown_player",
                                                Placeholder.unparsed("player", name));
                                        return;
                                    }
                                    var target = ref.get();
                                    adminLog.record(
                                            sender,
                                            "log.view",
                                            target.uuid().toString(),
                                            categoryArg + " p" + page);
                                    var _ =
                                            logs.recent(
                                                            target.uuid(),
                                                            category,
                                                            (page - 1) * PAGE,
                                                            PAGE + 1)
                                                    .thenAcceptAsync(
                                                            rows -> {
                                                                messages.send(
                                                                        sender,
                                                                        "playerlog.header",
                                                                        Placeholder.unparsed(
                                                                                "player",
                                                                                target.name()),
                                                                        Placeholder.unparsed(
                                                                                "category",
                                                                                categoryArg),
                                                                        Placeholder.unparsed(
                                                                                "page",
                                                                                String.valueOf(
                                                                                        page)));
                                                                show(
                                                                        sender,
                                                                        rows.subList(
                                                                                0,
                                                                                Math.min(
                                                                                        PAGE,
                                                                                        rows
                                                                                                .size())),
                                                                        false);
                                                                if (rows.size() > PAGE) {
                                                                    messages.send(
                                                                            sender,
                                                                            "playerlog.more",
                                                                            Placeholder.unparsed(
                                                                                    "command",
                                                                                    "/harbor admin log "
                                                                                            + target
                                                                                                    .name()
                                                                                            + " "
                                                                                            + categoryArg
                                                                                            + " "
                                                                                            + (page
                                                                                                    + 1)));
                                                                }
                                                            },
                                                            tasks.main())
                                                    .exceptionally(e -> failed(sender));
                                });
        return 1;
    }

    private int near(CommandContext<CommandSourceStack> ctx, int radius, int hours) {
        CommandSender sender = ctx.getSource().getSender();
        if (!(sender instanceof Player viewer)) {
            messages.send(sender, "playerlog.player_only");
            return 0;
        }
        Location at = java.util.Objects.requireNonNull(viewer.getLocation());
        adminLog.record(
                sender,
                "log.near",
                null,
                viewer.getWorld().getName()
                        + " "
                        + at.getBlockX()
                        + " "
                        + at.getBlockY()
                        + " "
                        + at.getBlockZ()
                        + " r"
                        + radius
                        + " "
                        + hours
                        + "h");
        var _ =
                logs.near(
                                viewer.getWorld().getName(),
                                at.getBlockX(),
                                at.getBlockY(),
                                at.getBlockZ(),
                                radius,
                                Instant.now().minus(Duration.ofHours(hours)),
                                NEAR_SHOWN)
                        .thenAcceptAsync(
                                rows -> {
                                    messages.send(
                                            sender,
                                            "playerlog.near_header",
                                            Placeholder.unparsed("radius", String.valueOf(radius)),
                                            Placeholder.unparsed("hours", String.valueOf(hours)),
                                            Placeholder.unparsed(
                                                    "count", String.valueOf(rows.size())));
                                    show(sender, rows, true);
                                },
                                tasks.main())
                        .exceptionally(e -> failed(sender));
        return 1;
    }

    private int find(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        String text = StringArgumentType.getString(ctx, "text");
        int days = Math.max(1, logs.balance().integer("player_log.find_days", 7));
        adminLog.record(sender, "log.find", null, text);
        var _ =
                logs.find(text, null, Instant.now().minus(Duration.ofDays(days)), FIND_SHOWN)
                        .thenAcceptAsync(
                                rows -> {
                                    messages.send(
                                            sender,
                                            "playerlog.find_header",
                                            Placeholder.unparsed("text", text),
                                            Placeholder.unparsed("days", String.valueOf(days)),
                                            Placeholder.unparsed(
                                                    "count", String.valueOf(rows.size())));
                                    show(sender, rows, true);
                                },
                                tasks.main())
                        .exceptionally(e -> failed(sender));
        return 1;
    }

    private void show(CommandSender sender, List<PlayerLogWriter.Row> rows, boolean withName) {
        if (rows.isEmpty()) {
            messages.send(sender, "playerlog.empty");
            return;
        }
        for (PlayerLogWriter.Row row : rows) {
            String detail = row.detail();
            String name = row.name();
            messages.send(
                    sender,
                    withName ? "playerlog.line_named" : "playerlog.line",
                    Placeholder.unparsed("time", time.format(row.at())),
                    Placeholder.unparsed("server", row.server()),
                    Placeholder.unparsed("action", row.action()),
                    Placeholder.unparsed("detail", detail == null ? "" : detail),
                    Placeholder.unparsed("where", where(row)),
                    Placeholder.unparsed(
                            "player", name != null ? name : row.uuid().toString().substring(0, 8)));
        }
    }

    private static String where(PlayerLogWriter.Row row) {
        String world = row.world();
        Integer x = row.x();
        Integer y = row.y();
        Integer z = row.z();
        if (world == null || x == null || y == null || z == null) {
            return "";
        }
        return world + " " + x + " " + y + " " + z;
    }

    private @Nullable Void failed(CommandSender sender) {
        tasks.main().execute(() -> messages.send(sender, "playerlog.failed"));
        return null;
    }
}
