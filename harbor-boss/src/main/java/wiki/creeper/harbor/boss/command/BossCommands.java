package wiki.creeper.harbor.boss.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.BossRecordService;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.api.BossService;
import wiki.creeper.harbor.boss.api.EncounterInfo;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.api.WorldBossService;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.boss.encounter.CameraToggle;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.instance.InstanceManager;
import wiki.creeper.harbor.boss.world.WorldBossManager;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * /boss (/보스) info · records · claim · enter · role, /harbor boss start · end · world · pending ·
 * debug · list (docs 20 10.5). All admin commands are written to admin_log.
 */
public final class BossCommands {

    private final HarborApi api;
    private final EncounterManager encounters;
    private final BossArguments arguments;
    private final BossLabels labels;
    private final BossBrowser browser;
    private final WorldBossManager world;
    private final InstanceManager instances;

    public BossCommands(
            HarborApi api,
            EncounterManager encounters,
            BossRecordService records,
            WorldBossManager world,
            InstanceManager instances) {
        this.api = api;
        this.encounters = encounters;
        this.arguments = new BossArguments(encounters);
        this.labels = new BossLabels(api, encounters);
        browser = new BossBrowser(api, encounters, records);
        this.world = world;
        this.instances = instances;
    }

    // ------------------------------------------------------------------ Player commands

    public void registerPlayerCommands(Commands commands) {
        var raids = new RaidEntryCommand(api, encounters, instances);
        LiteralArgumentBuilder<CommandSourceStack> root =
                Commands.literal("보스")
                        .requires(src -> src.getSender().hasPermission("harbor.boss"))
                        .executes(ctx -> browser.open(ctx.getSource().getSender(), ""))
                        .then(
                                Commands.literal("정보")
                                        .executes(
                                                ctx ->
                                                        browser.open(
                                                                ctx.getSource().getSender(), "정보"))
                                        .then(arguments.playerBoss(false).executes(this::info)))
                        .then(
                                Commands.literal("기록")
                                        .executes(
                                                ctx ->
                                                        browser.open(
                                                                ctx.getSource().getSender(), "기록"))
                                        .then(arguments.playerBoss(true).executes(this::records)))
                        .then(
                                Commands.literal("보상")
                                        .requires(BossCommands::isPlayer)
                                        .executes(this::claim))
                        .then(
                                Commands.literal("입장")
                                        .requires(BossCommands::isPlayer)
                                        .executes(raids::show)
                                        .then(raids.argument().executes(raids::enter)))
                        .then(
                                Commands.literal("역할")
                                        .requires(BossCommands::isPlayer)
                                        .executes(
                                                ctx ->
                                                        browser.open(
                                                                ctx.getSource().getSender(), "역할"))
                                        .then(PartyCommands.roleArg().executes(this::role)))
                        .then(
                                Commands.literal("카메라")
                                        .requires(BossCommands::isPlayer)
                                        .executes(
                                                ctx ->
                                                        CameraToggle.run(
                                                                api,
                                                                ctx.getSource().getExecutor())));
        commands.register(root.build(), "보스전 정보·기록·보상", List.of());
    }

    private static boolean isPlayer(CommandSourceStack src) {
        return src.getExecutor() instanceof Player;
    }

    private int info(CommandContext<CommandSourceStack> ctx) {
        return browser.show(
                ctx.getSource().getSender(),
                StringArgumentType.getString(ctx, "보스명"),
                false,
                false,
                0);
    }

    private int records(CommandContext<CommandSourceStack> ctx) {
        String input = StringArgumentType.getString(ctx, "보스명").strip();
        String query = EntryNames.recordName(input);
        return browser.show(ctx.getSource().getSender(), query, true, !input.equals(query), 0);
    }

    private int claim(CommandContext<CommandSourceStack> ctx) {
        encounters
                .rewards()
                .deliverPending(
                        java.util.Objects.requireNonNull((Player) ctx.getSource().getExecutor()),
                        true);
        return Command.SINGLE_SUCCESS;
    }

    /**
     * Role in the current encounter during preparation, otherwise the preferred role (BossProfile).
     */
    private int role(CommandContext<CommandSourceStack> ctx) {
        Player p =
                java.util.Objects.requireNonNull(
                        java.util.Objects.requireNonNull((Player) ctx.getSource().getExecutor()));
        Optional<BossRole> role = PartyCommands.role(ctx);
        if (role.isEmpty()) {
            api.messages().send(p, "boss.role.unknown");
            return 0;
        }
        if (!encounters.chooseRole(p.getUniqueId(), role.get())) {
            var hp = api.players().get(p);
            hp.set(
                    EncounterManager.PROFILE,
                    hp.get(EncounterManager.PROFILE).withPreferred(role.get()));
        }
        api.messages()
                .send(
                        p,
                        "boss.role.preferred",
                        Placeholder.component(
                                "role", api.messages().get("boss.role." + role.get().key())));
        return Command.SINGLE_SUCCESS;
    }

    // ------------------------------------------------------------------ Admin commands

    /** /harbor boss … (Core checks harbor.admin.boss; sub-permissions are checked here). */
    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        return Commands.literal("boss")
                .then(
                        perm(Commands.literal("start"), "start")
                                .then(
                                        arguments
                                                .bossArg()
                                                .executes(ctx -> start(ctx, false))
                                                .then(
                                                        Commands.argument(
                                                                        "target",
                                                                        ArgumentTypes.player())
                                                                .executes(
                                                                        ctx -> start(ctx, true)))))
                .then(
                        perm(Commands.literal("end"), "end")
                                .then(
                                        encounterArg()
                                                .then(
                                                        Commands.argument(
                                                                        "result",
                                                                        StringArgumentType.word())
                                                                .suggests(
                                                                        (c, b) -> {
                                                                            b.suggest("clear");
                                                                            b.suggest("fail");
                                                                            b.suggest("abort");
                                                                            return b.buildFuture();
                                                                        })
                                                                .executes(this::end))))
                .then(
                        perm(Commands.literal("world"), "world")
                                .then(
                                        Commands.literal("start")
                                                .then(
                                                        arguments
                                                                .bossArg()
                                                                .executes(this::worldStart)))
                                .then(Commands.literal("resume").executes(this::worldResume))
                                .then(Commands.literal("stop").executes(this::worldStop))
                                .then(Commands.literal("status").executes(this::worldStatus)))
                .then(
                        perm(Commands.literal("pending"), "pending")
                                .then(
                                        Commands.argument("target", ArgumentTypes.player())
                                                .executes(ctx -> pending(ctx, false))
                                                .then(
                                                        Commands.literal("redeliver")
                                                                .executes(
                                                                        ctx ->
                                                                                pending(
                                                                                        ctx,
                                                                                        true)))))
                .then(
                        perm(Commands.literal("debug"), "debug")
                                .then(encounterArg().executes(this::debug)))
                .then(perm(Commands.literal("list"), "debug").executes(this::list));
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T perm(
            T builder, String sub) {
        return builder.requires(src -> src.getSender().hasPermission("harbor.admin.boss." + sub));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> encounterArg() {
        return Commands.argument("encounter", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            for (EncounterInfo e : encounters.encounters()) {
                                b.suggest(e.id().toString());
                            }
                            return b.buildFuture();
                        });
    }

    private Optional<UUID> encounterId(CommandContext<CommandSourceStack> ctx) {
        try {
            return Optional.of(UUID.fromString(StringArgumentType.getString(ctx, "encounter")));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private int start(CommandContext<CommandSourceStack> ctx, boolean other)
            throws CommandSyntaxException {
        CommandSender sender = ctx.getSource().getSender();
        Optional<BossDef> def = arguments.boss(ctx);
        if (def.isEmpty()) {
            api.messages().send(sender, "boss.cmd.unknown_boss");
            return 0;
        }
        Player leader;
        if (other) {
            leader =
                    ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                            .resolve(ctx.getSource())
                            .getFirst();
        } else if (ctx.getSource().getExecutor() instanceof Player p) {
            leader = p;
        } else {
            api.messages().send(sender, "boss.cmd.need_player");
            return 0;
        }
        BossService.StartResult r = encounters.forceStart(def.get().id(), leader);
        api.messages()
                .send(
                        sender,
                        "boss.admin.start_result",
                        Placeholder.component(
                                "result",
                                api.messages()
                                        .get("boss.start." + r.name().toLowerCase(Locale.ROOT))));
        log(sender, "start", leader.getUniqueId().toString(), def.get().id() + " " + r);
        return r == BossService.StartResult.STARTED ? Command.SINGLE_SUCCESS : 0;
    }

    private int end(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<UUID> id = encounterId(ctx);
        EncounterState result =
                switch (StringArgumentType.getString(ctx, "result")) {
                    case "clear" -> EncounterState.CLEARED;
                    case "fail" -> EncounterState.FAILED;
                    default -> EncounterState.ABORTED;
                };
        if (id.isEmpty() || !encounters.forceEnd(id.get(), result)) {
            api.messages().send(sender, "boss.admin.no_encounter");
            return 0;
        }
        api.messages().send(sender, "boss.admin.done");
        log(sender, "end", id.get().toString(), result.name());
        return Command.SINGLE_SUCCESS;
    }

    private int worldStart(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<BossDef> def = arguments.boss(ctx);
        if (def.isEmpty()) {
            api.messages().send(sender, "boss.cmd.unknown_boss");
            return 0;
        }
        var _ = world.start(def.get().id()).thenAccept(r -> worldResult(sender, r));
        log(sender, "world.start", null, def.get().id().toString());
        return Command.SINGLE_SUCCESS;
    }

    private int worldResume(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        var _ = world.resume().thenAccept(r -> worldResult(sender, r));
        log(sender, "world.resume", null, null);
        return Command.SINGLE_SUCCESS;
    }

    private void worldResult(CommandSender sender, WorldBossService.StartResult r) {
        api.messages()
                .send(
                        sender,
                        "boss.admin.world_result",
                        Placeholder.component(
                                "result", api.messages().get(BossLabels.worldResultKey(r))));
    }

    private int worldStop(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        boolean ok = world.stop();
        api.messages().send(sender, ok ? "boss.admin.done" : "boss.admin.no_encounter");
        log(sender, "world.stop", null, null);
        return ok ? Command.SINGLE_SUCCESS : 0;
    }

    private int worldStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<wiki.creeper.harbor.boss.api.WorldBossStatus> s = world.status();
        if (s.isEmpty()) {
            api.messages().send(sender, "boss.admin.no_encounter");
            return 0;
        }
        api.messages()
                .send(
                        sender,
                        "boss.admin.world_status",
                        Placeholder.component("boss", labels.bossLabel(s.get().boss())),
                        Placeholder.unparsed("stage", String.valueOf(s.get().stage())),
                        Placeholder.unparsed("percent", String.valueOf(s.get().percent())),
                        Placeholder.unparsed(
                                "participants", String.valueOf(s.get().participants())),
                        Placeholder.unparsed("server", s.get().server()),
                        Placeholder.component(
                                "state",
                                api.messages().get("boss.admin.state." + s.get().state().key())));
        return Command.SINGLE_SUCCESS;
    }

    private int pending(CommandContext<CommandSourceStack> ctx, boolean redeliver)
            throws CommandSyntaxException {
        CommandSender sender = ctx.getSource().getSender();
        Player target =
                ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                        .resolve(ctx.getSource())
                        .getFirst();
        if (redeliver) {
            encounters.rewards().deliverPending(target, true);
            api.messages().send(sender, "boss.admin.done");
            log(sender, "pending.redeliver", target.getUniqueId().toString(), null);
            return Command.SINGLE_SUCCESS;
        }
        var _ =
                encounters
                        .rewards()
                        .pending(target.getUniqueId())
                        .thenAccept(
                                list -> {
                                    api.messages()
                                            .send(
                                                    sender,
                                                    "boss.admin.pending_header",
                                                    Placeholder.unparsed(
                                                            "player", target.getName()),
                                                    Placeholder.unparsed(
                                                            "count", String.valueOf(list.size())));
                                    for (PendingReward r : list) {
                                        api.messages()
                                                .send(
                                                        sender,
                                                        "boss.admin.pending_line",
                                                        Placeholder.unparsed(
                                                                "id", r.id().toString()),
                                                        Placeholder.unparsed("kind", r.kind()),
                                                        Placeholder.unparsed(
                                                                "items", r.entries().toString()));
                                    }
                                });
        log(sender, "pending", target.getUniqueId().toString(), null);
        return Command.SINGLE_SUCCESS;
    }

    private int debug(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        Optional<UUID> id = encounterId(ctx);
        List<String> lines = id.map(encounters::debug).orElse(List.of());
        if (lines.isEmpty()) {
            api.messages().send(sender, "boss.admin.no_encounter");
            return 0;
        }
        for (String line : lines) {
            api.messages()
                    .send(sender, "boss.admin.debug_line", Placeholder.unparsed("line", line));
        }
        log(sender, "debug", id.get().toString(), null);
        return Command.SINGLE_SUCCESS;
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        List<EncounterInfo> all = encounters.encounters();
        api.messages()
                .send(
                        sender,
                        "boss.admin.list_header",
                        Placeholder.unparsed("count", String.valueOf(all.size())),
                        Placeholder.unparsed(
                                "reservations", String.valueOf(instances.reservations())));
        for (EncounterInfo e : all) {
            api.messages()
                    .send(
                            sender,
                            "boss.admin.list_line",
                            Placeholder.component("id", labels.encounterLabel(sender, e.id())),
                            Placeholder.component("boss", labels.bossLabel(e.boss())),
                            Placeholder.component(
                                    "state",
                                    api.messages().get("boss.admin.state." + e.state().key())),
                            Placeholder.unparsed("members", String.valueOf(e.members().size())),
                            Placeholder.unparsed(
                                    "hp", String.valueOf(Math.round(e.hpRatio() * 100))));
        }
        return Command.SINGLE_SUCCESS;
    }

    private void log(
            CommandSender sender,
            String action,
            @org.jspecify.annotations.Nullable String target,
            @org.jspecify.annotations.Nullable String detail) {
        String admin = sender instanceof Player p ? p.getUniqueId().toString() : "CONSOLE";
        var _ =
                api.database()
                        .asyncVoid(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "INSERT INTO admin_log (admin, action, target,"
                                                            + " detail) VALUES (?, ?, ?, ?)")) {
                                        ps.setString(1, admin);
                                        ps.setString(2, "boss." + action);
                                        ps.setString(3, target);
                                        ps.setString(4, detail);
                                        ps.executeUpdate();
                                    }
                                });
    }
}
