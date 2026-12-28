package wiki.creeper.harbor.boss.dungeon;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.boss.command.EntryNames;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/**
 * Dungeon commands.
 *
 * <ul>
 *   <li>/던전 입장 &lt;던전&gt; · /던전 나가기 · /던전 정보 &lt;던전&gt; · /던전 기록 &lt;던전&gt;
 *   <li>/harbor dungeon start &lt;dungeon&gt; [player] · end &lt;all|player&gt; · list · skip ·
 *       build &lt;dungeon&gt; (sub-permissions harbor.admin.dungeon.&lt;sub&gt;)
 * </ul>
 */
public final class DungeonCommands {

    private final DungeonManager mgr;
    private final DungeonGuide guide;

    public DungeonCommands(DungeonManager mgr) {
        this.mgr = mgr;
        this.guide = new DungeonGuide(mgr);
    }

    public Listener guideListener() {
        return guide;
    }

    public void registerPlayerCommands(Commands commands) {
        LiteralArgumentBuilder<CommandSourceStack> root =
                Commands.literal("던전")
                        .requires(src -> src.getSender().hasPermission("harbor.dungeon"))
                        .executes(
                                ctx ->
                                        ctx.getSource().getExecutor() instanceof Player p
                                                ? guide.open(p)
                                                : info(ctx))
                        .then(
                                Commands.literal("입장")
                                        .requires(DungeonCommands::isPlayer)
                                        .executes(this::enter)
                                        .then(playerArg().executes(this::enter)))
                        .then(
                                Commands.literal("나가기")
                                        .requires(DungeonCommands::isPlayer)
                                        .executes(this::leave))
                        .then(
                                Commands.literal("갈림길")
                                        .requires(DungeonCommands::isPlayer)
                                        .executes(this::branch))
                        .then(
                                Commands.literal("정보")
                                        .executes(this::info)
                                        .then(playerArg().executes(this::info)))
                        .then(
                                Commands.literal("기록")
                                        .executes(this::records)
                                        .then(playerArg().executes(this::records)));
        commands.register(root.build(), "해저 유적 던전 입장·정보·기록", List.of());
    }

    private static boolean isPlayer(CommandSourceStack src) {
        return src.getExecutor() instanceof Player;
    }

    /** Player commands can accept an unquoted display name including spaces. */
    private RequiredArgumentBuilder<CommandSourceStack, String> playerArg() {
        return Commands.argument("던전명", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            for (DungeonDef def : mgr.definitions()) {
                                EntryNames.suggest(b, def.id(), def.name(), false);
                            }
                            return b.buildFuture();
                        });
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> dungeonArg() {
        return Commands.argument("dungeon", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            for (DungeonDef d : mgr.definitions()) {
                                b.suggest(d.id().name());
                            }
                            return b.buildFuture();
                        });
    }

    private Optional<DungeonDef> dungeon(CommandContext<CommandSourceStack> ctx) {
        boolean playerName =
                ctx.getNodes().stream().anyMatch(n -> n.getNode().getName().equals("던전명"));
        if (!playerName
                && ctx.getNodes().stream()
                        .noneMatch(n -> n.getNode().getName().equals("dungeon"))) {
            return mgr.definition(DungeonGuide.PALACE);
        }
        String input = StringArgumentType.getString(ctx, playerName ? "던전명" : "dungeon");
        return mgr.definitions().stream()
                .filter(d -> EntryNames.matches(input, d.id(), d.name()))
                .findFirst();
    }

    private int enter(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        Optional<DungeonDef> def = dungeon(ctx);
        if (def.isEmpty()) {
            mgr.messages().send(p, "dungeon.cmd.unknown");
            return 0;
        }
        DungeonEntry.Result r = mgr.entry().request(p, def.get(), DungeonEntry.Source.COMMAND);
        if (r != DungeonEntry.Result.STARTED) {
            mgr.messages().send(p, r.key());
            return 0;
        }
        return Command.SINGLE_SUCCESS;
    }

    private int leave(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty()) {
            mgr.messages().send(p, "dungeon.leave.not_in");
            return 0;
        }
        mgr.leave(run.get(), p.getUniqueId(), true);
        mgr.messages().send(p, "dungeon.leave.left");
        if (run.get().members.isEmpty()) {
            mgr.end(run.get(), DungeonEndEvent.Result.FAILED, "dungeon.end.empty", true);
        }
        return Command.SINGLE_SUCCESS;
    }

    /** /던전 갈림길: reopens the branch choice (the chooser picks, others can look). */
    private int branch(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) return 0;
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty()) {
            mgr.messages().send(p, "dungeon.leave.not_in");
            return 0;
        }
        mgr.paths.open(p, run.get());
        return Command.SINGLE_SUCCESS;
    }

    private int info(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<DungeonDef> def = dungeon(ctx);
        if (def.isEmpty()) {
            mgr.messages().send(sender, "dungeon.cmd.unknown");
            return 0;
        }
        DungeonDef d = def.get();
        mgr.messages()
                .send(
                        sender,
                        "dungeon.cmd.info",
                        Placeholder.parsed("dungeon", d.name()),
                        Placeholder.unparsed(
                                "rooms",
                                // Rooms of one run (a random layout draws from a bigger pool)
                                String.valueOf(
                                        wiki.creeper.harbor.boss.logic.DungeonPlan.roll(d, 0)
                                                .size())),
                        Placeholder.unparsed("min", String.valueOf(d.partyMin())),
                        Placeholder.unparsed("max", String.valueOf(d.partyMax())),
                        Placeholder.unparsed("time", DungeonManager.clock(d.timeLimit())),
                        Placeholder.unparsed("lives", String.valueOf(d.lives())),
                        Placeholder.unparsed("daily", String.valueOf(d.daily())));
        mgr.paths.affixLine(sender, d);
        if (d.id().name().equals(DungeonGuide.PALACE)) guide.directions(sender);
        if (sender instanceof Player p) {
            String key = WeeklyLimitService.requireKey(d.dayKey(mgr.api.time().gameDay()));
            var _ =
                    SeasonServices.limits()
                            .remaining(p.getUniqueId(), key, d.daily())
                            .thenAcceptAsync(
                                    r ->
                                            mgr.messages()
                                                    .send(
                                                            p,
                                                            "dungeon.cmd.daily",
                                                            Placeholder.unparsed(
                                                                    "left",
                                                                    String.valueOf(r.remaining())),
                                                            Placeholder.unparsed(
                                                                    "limit",
                                                                    String.valueOf(d.daily()))),
                                    mgr.tasks.main());
        }
        return Command.SINGLE_SUCCESS;
    }

    private int records(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<DungeonDef> def = dungeon(ctx);
        if (def.isEmpty()) {
            mgr.messages().send(sender, "dungeon.cmd.unknown");
            return 0;
        }
        var _ =
                mgr.rewards
                        .top(def.get(), 10)
                        .thenAcceptAsync(
                                list -> {
                                    mgr.messages()
                                            .send(
                                                    sender,
                                                    "dungeon.cmd.records",
                                                    Placeholder.parsed(
                                                            "dungeon", def.get().name()));
                                    if (list.isEmpty()) {
                                        mgr.messages().send(sender, "dungeon.cmd.no_record");
                                    }
                                    int rank = 1;
                                    for (var r : list) {
                                        mgr.messages()
                                                .send(
                                                        sender,
                                                        "dungeon.cmd.record_line",
                                                        Placeholder.unparsed(
                                                                "rank", String.valueOf(rank++)),
                                                        Placeholder.unparsed("player", r.name()),
                                                        Placeholder.unparsed(
                                                                "time",
                                                                DungeonManager.clock(
                                                                        (int) (r.bestMs() / 1000))),
                                                        Placeholder.unparsed(
                                                                "clears",
                                                                String.valueOf(r.clears())));
                                    }
                                },
                                mgr.tasks.main());
        return Command.SINGLE_SUCCESS;
    }

    // ------------------------------------------------------------------ Admin

    /** /harbor dungeon … (Core checks harbor.admin.dungeon; sub-permissions are checked here). */
    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        return Commands.literal("dungeon")
                .then(
                        perm(Commands.literal("start"), "start")
                                .then(
                                        dungeonArg()
                                                .executes(ctx -> start(ctx, false))
                                                .then(
                                                        Commands.argument(
                                                                        "target",
                                                                        ArgumentTypes.player())
                                                                .executes(
                                                                        ctx -> start(ctx, true)))))
                .then(
                        perm(Commands.literal("end"), "end")
                                .then(Commands.literal("all").executes(ctx -> end(ctx, false)))
                                .then(
                                        Commands.argument("target", ArgumentTypes.player())
                                                .executes(ctx -> end(ctx, true))))
                .then(perm(Commands.literal("skip"), "skip").executes(this::skip))
                .then(perm(Commands.literal("list"), "list").executes(this::list))
                .then(
                        perm(Commands.literal("build"), "build")
                                .then(dungeonArg().executes(this::build)));
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T perm(
            T builder, String sub) {
        return builder.requires(
                src -> src.getSender().hasPermission("harbor.admin.dungeon." + sub));
    }

    private Optional<Player> target(CommandContext<CommandSourceStack> ctx, boolean explicit) {
        if (!explicit) {
            return ctx.getSource().getExecutor() instanceof Player p
                    ? Optional.of(p)
                    : Optional.empty();
        }
        try {
            List<Player> list =
                    ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                            .resolve(ctx.getSource());
            return list.isEmpty() ? Optional.empty() : Optional.of(list.getFirst());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return Optional.empty();
        }
    }

    private int start(CommandContext<CommandSourceStack> ctx, boolean explicit) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<DungeonDef> def = dungeon(ctx);
        Optional<Player> target = target(ctx, explicit);
        if (def.isEmpty() || target.isEmpty()) {
            mgr.messages().send(sender, "dungeon.cmd.unknown");
            return 0;
        }
        DungeonEntry.Result r =
                mgr.entry().request(target.get(), def.get(), DungeonEntry.Source.ADMIN);
        mgr.messages().send(sender, r.key());
        mgr.api
                .adminLog()
                .record(
                        actor(sender),
                        "dungeon.start",
                        target.get().getUniqueId(),
                        def.get().id().name() + " " + r);
        return r == DungeonEntry.Result.STARTED ? Command.SINGLE_SUCCESS : 0;
    }

    private int end(CommandContext<CommandSourceStack> ctx, boolean explicit) {
        CommandSender sender = ctx.getSource().getSender();
        List<DungeonRun> targets;
        if (explicit) {
            Optional<Player> p = target(ctx, true);
            targets = p.flatMap(pl -> mgr.runOf(pl.getUniqueId())).stream().toList();
        } else {
            targets = List.copyOf(mgr.runs());
        }
        for (DungeonRun run : targets) {
            mgr.end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.admin", false);
        }
        mgr.messages()
                .send(
                        sender,
                        "dungeon.cmd.ended",
                        Placeholder.unparsed("count", String.valueOf(targets.size())));
        mgr.api.adminLog().record(actor(sender), "dungeon.end", null, targets.size() + " runs");
        return Command.SINGLE_SUCCESS;
    }

    /** Clears the active room of the sender's run (testing). */
    private int skip(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        Optional<DungeonRun> run = mgr.runOf(p.getUniqueId());
        if (run.isEmpty() || run.get().state != DungeonRun.State.RUNNING) {
            mgr.messages().send(sender, "dungeon.leave.not_in");
            return 0;
        }
        UUID fight = run.get().encounter;
        if (fight != null) {
            // Boss room: end the fight as cleared (the end event clears the room)
            mgr.encounters.forceEnd(fight, wiki.creeper.harbor.boss.api.EncounterState.CLEARED);
            return Command.SINGLE_SUCCESS;
        }
        run.get().bossRetry = 0;
        mgr.rooms.clearMobs(run.get());
        mgr.rooms.done(run.get());
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        if (mgr.runs().isEmpty()) {
            mgr.messages().send(sender, "dungeon.cmd.none");
            return Command.SINGLE_SUCCESS;
        }
        for (DungeonRun run : mgr.runs()) {
            mgr.messages()
                    .send(
                            sender,
                            "dungeon.cmd.list_line",
                            Placeholder.unparsed("id", run.id.toString()),
                            Placeholder.unparsed("info", describe(run)));
        }
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Builds the dungeon in the spare preview cell (index = cells, never used by runs) and
     * teleports the sender to its first room (checking the structures and markers in game).
     */
    private int build(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<DungeonDef> def = dungeon(ctx);
        if (def.isEmpty()) {
            mgr.messages().send(sender, "dungeon.cmd.unknown");
            return 0;
        }
        World world = mgr.world.ensure(def.get().world());
        if (world == null) {
            mgr.messages().send(sender, "dungeon.enter.no_world");
            return 0;
        }
        var _ =
                mgr.world
                        .preview(def.get(), world, mgr.layout())
                        .whenCompleteAsync(
                                (rooms, err) -> {
                                    if (err != null) {
                                        mgr.log.error("던전 구조물 미리보기 실패", err);
                                        mgr.messages()
                                                .send(
                                                        sender,
                                                        "dungeon.cmd.build_missing",
                                                        Placeholder.unparsed(
                                                                "files", def.get().id().name()));
                                        return;
                                    }
                                    int markers =
                                            rooms.stream().mapToInt(r -> r.markers().size()).sum();
                                    for (var r : rooms) {
                                        mgr.log.info(
                                                "던전 방 {} 배치 · 블록 {}개 · 표식 {}개",
                                                r.def().id(),
                                                r.size().getBlockX()
                                                        * r.size().getBlockY()
                                                        * r.size().getBlockZ(),
                                                r.markers().size());
                                    }
                                    mgr.messages()
                                            .send(
                                                    sender,
                                                    "dungeon.cmd.built",
                                                    Placeholder.unparsed(
                                                            "rooms", String.valueOf(rooms.size())),
                                                    Placeholder.unparsed(
                                                            "markers", String.valueOf(markers)));
                                    if (ctx.getSource().getExecutor() instanceof Player p
                                            && p.isOnline()
                                            && !mgr.parties.busy(p.getUniqueId())) {
                                        BossItems.teleport(p, rooms.getFirst().spawn());
                                    }
                                    mgr.api
                                            .adminLog()
                                            .record(
                                                    actor(sender),
                                                    "dungeon.build",
                                                    null,
                                                    def.get().id().name());
                                },
                                mgr.tasks.main());
        return Command.SINGLE_SUCCESS;
    }

    private static String actor(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId().toString() : "CONSOLE";
    }

    /** Debug line for /harbor dungeon list. */
    private static String describe(DungeonRun run) {
        return run.def.id().name()
                + " cell="
                + run.cell
                + " room="
                + (run.room + 1)
                + "/"
                + run.roomCount()
                + (run.roomCleared ? "(clear)" : "")
                + (run.choosing ? "(branch)" : "")
                + " affixes="
                + run.affixes.stream().map(DungeonDef.Affix::id).toList()
                + " bonus="
                + run.bonus
                + " lives="
                + run.lives
                + " time="
                + DungeonManager.clock(run.timeLeft)
                + " members="
                + run.members.size();
    }
}
