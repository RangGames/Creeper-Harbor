package wiki.creeper.harbor.jobs.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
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
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.service.CapstoneService;
import wiki.creeper.harbor.jobs.service.CatchUpService;
import wiki.creeper.harbor.jobs.service.JobAdjustments;
import wiki.creeper.harbor.jobs.service.JobAdjustments.Operation;
import wiki.creeper.harbor.jobs.service.JobsManager;

/**
 * /직업, /스킬, /harbor admin jobs … (docs 20 2.5). Core does not write admin commands to admin_log, so
 * they are logged here.
 */
public final class JobCommands {

    private static final List<String> RESET_SCOPES = JobsManager.RESET_SCOPES;

    private final HarborApi api;
    private final JobsManager jobs;
    private final SkillMenu menu;
    private final CapstoneService capstones;
    private final CatchUpService catchUp;

    public JobCommands(
            HarborApi api,
            JobsManager jobs,
            SkillMenu menu,
            CapstoneService capstones,
            CatchUpService catchUp) {
        this.api = api;
        this.jobs = jobs;
        this.menu = menu;
        this.capstones = capstones;
        this.catchUp = catchUp;
    }

    /** Player commands (registered in the Paper COMMANDS event). */
    public void registerPlayerCommands(Commands commands) {
        new JobPlayerCommands(api, jobs, menu, capstones)
                .register(commands, this::info, this::effects);
    }

    private void effects(Player player) {
        HarborPlayer hp = api.players().get(player);
        var msg = api.messages();
        var data = jobs.data(hp);
        var def = jobs.lineDef(hp.jobLine().orElse(null)).orElse(null);
        var screen = new JobDialog(api, player);
        var body = new java.util.ArrayList<Component>();
        body.add(
                msg.get(
                        "jobs.info.investment",
                        JobDialog.value("balance", jobs.skillPoints(hp.uuid())),
                        JobDialog.value("paid", jobs.pointsIn(data, n -> true)),
                        JobDialog.value("stored", data.overflowExp())));
        body.add(Component.empty());
        if (def == null) body.add(msg.get("jobs.info.no_line"));
        else {
            JobPlayerCommands.passives(api, body, def, hp.jobTier().level());
            if (hp.jobTier() == JobTier.THIRD) body.add(capstones.summary(player));
            body.add(Component.empty());
            body.add(msg.get("jobs.info.manage"));
        }
        screen.command("techniques", "기술");
        screen.command("lines", "직업 목록");
        screen.command("tree", "스킬");
        screen.command("learned", "스킬 보유");
        screen.command("management", "직업 관리");
        screen.home();
        screen.show("effects", body);
    }

    private void info(Player player) {
        HarborPlayer hp = api.players().get(player);
        JobState state = jobs.state(player.getUniqueId());
        MessageService msg = api.messages();
        String job =
                jobs.lineDef(hp.jobLine().orElse(null))
                        .map(d -> d.name(hp.jobTier().level()))
                        .orElseGet(() -> plain(msg.get("jobs.info.apprentice")));
        var data = jobs.data(hp);
        long balance = jobs.skillPoints(hp.uuid());
        long learned = jobs.nodes().values().stream().filter(n -> data.rank(n.id()) > 0).count();
        var quality = jobs.qualityCap(hp.uuid());
        boolean last = hp.jobTier() == JobTier.THIRD;
        JobTier next = last ? JobTier.THIRD : JobTier.of(hp.jobTier().level() + 1);
        long limit = jobs.curve().need(state.level());
        int target = jobs.balance().advanceLevel(next);
        var sheet =
                new JobPanel(
                        JobArt.overview(
                                state,
                                job,
                                quality.stars(),
                                balance,
                                learned,
                                data.overflowExp(),
                                limit,
                                target));
        sheet.onBack(() -> info(player));
        Component growth;
        if (state.level() >= jobs.curve().maxLevel()) {
            growth =
                    msg.get(
                            "jobs.commands.max",
                            Placeholder.unparsed("level", String.valueOf(state.level())));
        } else if (state.level() >= state.levelCap()) {
            growth =
                    msg.get(
                            "jobs.commands.waiting",
                            Placeholder.unparsed("level", String.valueOf(state.level())),
                            Placeholder.unparsed("stored", String.valueOf(data.overflowExp())),
                            Placeholder.unparsed("limit", String.valueOf(limit)));
        } else if (state.nextLevelExp() == 0) {
            growth = msg.get("jobs.commands.first");
        } else {
            growth =
                    msg.get(
                            "jobs.info.level",
                            Placeholder.unparsed("level", String.valueOf(state.level())),
                            Placeholder.unparsed("cap", String.valueOf(state.levelCap())),
                            Placeholder.unparsed("exp", String.valueOf(state.exp())),
                            Placeholder.unparsed("need", String.valueOf(state.nextLevelExp())));
        }
        sheet.command(
                player,
                0,
                9,
                2,
                MenuIcons.of(
                        Material.WRITABLE_BOOK,
                        msg.get(
                                "jobs.info.job",
                                Placeholder.unparsed("job", job),
                                Placeholder.unparsed("tier", String.valueOf(hp.jobTier().level()))),
                        List.of(growth, msg.get("jobs.technique.open"))),
                "직업 기술");
        sheet.area(
                18,
                3,
                2,
                MenuIcons.of(
                        Material.NETHER_STAR,
                        msg.get(
                                "jobs.info.quality_cap",
                                QualityStars.placeholder(api, "stars", quality.display())),
                        List.of()),
                null);
        sheet.command(
                player,
                21,
                3,
                2,
                MenuIcons.of(
                        Material.NAUTILUS_SHELL,
                        msg.get(
                                "jobs.panel.points",
                                Placeholder.unparsed("amount", String.valueOf(balance))),
                        List.of()),
                "물비늘");
        sheet.command(
                player,
                24,
                3,
                2,
                MenuIcons.of(
                        Material.BOOK,
                        msg.get(
                                "jobs.panel.learned",
                                Placeholder.unparsed("amount", String.valueOf(learned))),
                        List.of()),
                "스킬 보유");
        var advance =
                MenuIcons.of(
                        Material.COMPASS,
                        msg.get(last ? "jobs.panel.ultimate" : "jobs.panel.next"),
                        last
                                ? List.of()
                                : List.of(
                                        msg.get(
                                                "jobs.info.next",
                                                Placeholder.unparsed(
                                                        "level", String.valueOf(target)),
                                                Placeholder.unparsed(
                                                        "gold",
                                                        String.format(
                                                                Locale.ROOT,
                                                                "%,d",
                                                                jobs.balance()
                                                                        .advanceCost(next))))));
        String command = last ? "궁극기 확인" : "직업 전직";
        sheet.command(player, 36, 9, 1, advance, command);
        sheet.command(
                player,
                45,
                3,
                1,
                MenuIcons.of(Material.PAPER, msg.get("jobs.panel.effects"), List.of()),
                "직업 효과");
        sheet.command(player, 48, 3, 1, advance, command);
        sheet.area(
                51,
                3,
                1,
                MenuIcons.of(Material.ENCHANTED_BOOK, msg.get("jobs.panel.skills"), List.of()),
                e -> sheet.afterClick(player, () -> menu.open(player, 0)));
        sheet.guide(GuideTopic.JOBS).open(player);
    }

    private void adminPanel(Player player) {
        if (!player.hasPermission("harbor.admin.jobs")) {
            player.closeInventory();
            return;
        }
        var msg = api.messages();
        var median = catchUp.median();
        var rules =
                jobs.balance().catchUps().stream()
                        .sorted(
                                java.util.Comparator.comparingInt(
                                        wiki.creeper.harbor.jobs.content.JobsBalance.CatchUp::week))
                        .toList();
        var sheet = new JobPanel(JobArt.admin(median, rules));
        sheet.detached();
        sheet.onBack(() -> adminPanel(player));
        sheet.area(
                0,
                9,
                2,
                MenuIcons.of(
                        Material.SPYGLASS,
                        msg.get(
                                "jobs.admin.median",
                                Placeholder.unparsed(
                                        "median", median.map(String::valueOf).orElse("-"))),
                        List.of()),
                null);
        var text =
                rules.stream()
                        .map(
                                r ->
                                        msg.get(
                                                "jobs.panel.rule",
                                                Placeholder.unparsed(
                                                        "week", String.valueOf(r.week())),
                                                Placeholder.unparsed(
                                                        "gap", String.valueOf(r.gap())),
                                                Placeholder.unparsed(
                                                        "bonus",
                                                        String.valueOf(
                                                                Math.round(100 * r.bonus())))))
                        .toList();
        if (!text.isEmpty())
            sheet.area(
                    18,
                    9,
                    3,
                    MenuIcons.of(Material.PAPER, text.getFirst(), text.subList(1, text.size())),
                    null);
        sheet.area(
                45,
                4,
                1,
                MenuIcons.of(Material.BARRIER, msg.get("jobs.panel.close"), List.of()),
                e -> sheet.afterClick(player, player::closeInventory));
        sheet.area(
                50,
                4,
                1,
                MenuIcons.of(Material.CLOCK, msg.get("jobs.panel.refresh"), List.of()),
                e -> sheet.afterClick(player, () -> adminPanel(player)));
        sheet.guide(GuideTopic.JOBS).open(player);
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    /** /harbor admin jobs … (Core checks the permission harbor.admin.jobs). */
    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        return Commands.literal("jobs")
                .then(
                        Commands.literal("gui")
                                .requires(
                                        src ->
                                                src.getSender() instanceof Player
                                                        && src.getSender()
                                                                .hasPermission("harbor.admin.jobs"))
                                .executes(
                                        ctx -> {
                                            if (ctx.getSource().getSender()
                                                    instanceof Player player) adminPanel(player);
                                            return Command.SINGLE_SUCCESS;
                                        }))
                .then(Commands.literal("info").then(target().executes(this::adminInfo)))
                .then(adjustments(true))
                .then(adjustments(false))
                .then(Commands.literal("tier").then(target().then(tierArgument())))
                // Opens the job line picker for the sender to look at; nothing is changed
                .then(Commands.literal("select").executes(this::previewSelect))
                .then(Commands.literal("reset").then(target().then(resetArgument())))
                .then(
                        Commands.literal("cooldown")
                                .then(
                                        target().then(
                                                        Commands.literal("clear")
                                                                .executes(this::clearCooldown))))
                .then(
                        Commands.literal("median")
                                .executes(this::median)
                                .then(Commands.literal("recalc").executes(this::recalc)));
    }

    private RequiredArgumentBuilder<CommandSourceStack, Integer> tierArgument() {
        return Commands.argument("tier", IntegerArgumentType.integer(1, 3))
                .executes(ctx -> tier(ctx, null))
                .then(
                        Commands.argument("line", StringArgumentType.word())
                                .suggests(
                                        (ctx, b) -> {
                                            for (JobLine l : JobLine.values()) {
                                                b.suggest(l.key());
                                            }
                                            return b.buildFuture();
                                        })
                                .executes(
                                        ctx ->
                                                tier(
                                                        ctx,
                                                        StringArgumentType.getString(
                                                                ctx, "line"))));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> resetArgument() {
        return Commands.argument("scope", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            RESET_SCOPES.forEach(b::suggest);
                            return b.buildFuture();
                        })
                .executes(ctx -> reset(ctx, false))
                .then(
                        Commands.argument("refund", BoolArgumentType.bool())
                                .executes(
                                        ctx ->
                                                reset(
                                                        ctx,
                                                        BoolArgumentType.getBool(ctx, "refund"))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> adjustments(boolean level) {
        var root = Commands.literal(level ? "level" : "exp");
        for (var op : Operation.values()) {
            var who = target();
            if (op == Operation.RESET) {
                who.executes(ctx -> adjust(ctx, level, op, 0));
            } else {
                long min = !level && op == Operation.SET ? 0 : 1;
                long max = level ? jobs.curve().maxLevel() : Long.MAX_VALUE;
                who.then(
                        Commands.argument("amount", LongArgumentType.longArg(min, max))
                                .executes(
                                        ctx ->
                                                adjust(
                                                        ctx,
                                                        level,
                                                        op,
                                                        LongArgumentType.getLong(ctx, "amount"))));
            }
            root.then(Commands.literal(op.name().toLowerCase(Locale.ROOT)).then(who));
        }
        return root;
    }

    private int adjust(
            CommandContext<CommandSourceStack> ctx, boolean level, Operation op, long amount)
            throws CommandSyntaxException {
        Player p = player(ctx);
        var sender = ctx.getSource().getSender();
        var id = p.getUniqueId();
        var hp = api.players().get(id).orElse(null);
        if (hp == null || api.players().frozen(id)) {
            api.messages().send(sender, "jobs.admin.failed");
            return 0;
        }
        String before = progress(hp);
        JobAdjustments.apply(jobs, hp, level, op, amount);
        String after = progress(hp);
        String action = (level ? "level." : "exp.") + op.name().toLowerCase(Locale.ROOT);
        log(sender, action, p, amount + " " + before + " -> " + after);
        api.messages()
                .send(
                        sender,
                        "jobs.admin.adjusted",
                        Placeholder.unparsed("player", p.getName()),
                        Placeholder.unparsed("before", before),
                        Placeholder.unparsed("after", after));
        return Command.SINGLE_SUCCESS;
    }

    private String progress(HarborPlayer hp) {
        return "Lv." + hp.level() + " EXP " + hp.exp() + " (+" + jobs.data(hp).overflowExp() + ")";
    }

    private int clearCooldown(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Player p = player(ctx);
        var _ =
                capstones
                        .clearCooldown(p.getUniqueId())
                        .thenAccept(
                                ok -> {
                                    if (ok) done(ctx, "cooldown.clear", p, "");
                                    else
                                        api.messages()
                                                .send(
                                                        ctx.getSource().getSender(),
                                                        "jobs.admin.failed");
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int median(CommandContext<CommandSourceStack> ctx) {
        api.messages()
                .send(
                        ctx.getSource().getSender(),
                        "jobs.admin.median",
                        Placeholder.unparsed(
                                "median", catchUp.median().map(String::valueOf).orElse("-")));
        return Command.SINGLE_SUCCESS;
    }

    private int recalc(CommandContext<CommandSourceStack> ctx) {
        var _ = api.database().executor().submit(catchUp::recalculate);
        api.messages().send(ctx.getSource().getSender(), "jobs.admin.done");
        return Command.SINGLE_SUCCESS;
    }

    private int adminInfo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Player p = player(ctx);
        JobState state = jobs.state(p.getUniqueId());
        CommandSender sender = ctx.getSource().getSender();
        api.messages()
                .send(
                        sender,
                        "jobs.admin.info",
                        Placeholder.unparsed("player", p.getName()),
                        Placeholder.unparsed("line", state.line().map(JobLine::key).orElse("-")),
                        Placeholder.unparsed("tier", String.valueOf(state.tier().level())),
                        Placeholder.unparsed("level", String.valueOf(state.level())),
                        Placeholder.unparsed("exp", state.exp() + "/" + state.nextLevelExp()),
                        Placeholder.unparsed(
                                "skills", jobs.data(api.players().get(p)).skills().toString()),
                        Placeholder.unparsed(
                                "capstone", jobs.capstone(p.getUniqueId()).toString()));
        return Command.SINGLE_SUCCESS;
    }

    private int previewSelect(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getExecutor() instanceof Player player) {
            jobs.previewSelect(player);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int tier(CommandContext<CommandSourceStack> ctx, @Nullable String lineKey)
            throws CommandSyntaxException {
        Player p = player(ctx);
        JobTier tier = JobTier.of(IntegerArgumentType.getInteger(ctx, "tier"));
        JobLine line = null;
        if (lineKey != null) {
            Optional<JobLine> parsed =
                    Keyed.fromKey(JobLine.class, lineKey.toLowerCase(Locale.ROOT));
            if (parsed.isEmpty()) {
                api.messages().send(ctx.getSource().getSender(), "jobs.admin.bad_line");
                return 0;
            }
            line = parsed.get();
        }
        CommandSender sender = ctx.getSource().getSender();
        var _ =
                jobs.forceTier(p.getUniqueId(), tier, line)
                        .thenAccept(
                                ok ->
                                        api.messages()
                                                .send(
                                                        sender,
                                                        ok
                                                                ? "jobs.admin.done"
                                                                : "jobs.admin.failed"));
        log(sender, "tier", p, tier.level() + " " + lineKey);
        return Command.SINGLE_SUCCESS;
    }

    private int reset(CommandContext<CommandSourceStack> ctx, boolean refund)
            throws CommandSyntaxException {
        Player p = player(ctx);
        String scope = StringArgumentType.getString(ctx, "scope");
        if (!RESET_SCOPES.contains(scope)) {
            api.messages().send(ctx.getSource().getSender(), "jobs.admin.bad_scope");
            return 0;
        }
        CommandSender sender = ctx.getSource().getSender();
        var _ =
                jobs.adminReset(p.getUniqueId(), scope, refund)
                        .thenAccept(
                                ok ->
                                        api.messages()
                                                .send(
                                                        sender,
                                                        ok
                                                                ? "jobs.admin.done"
                                                                : "jobs.admin.failed"));
        log(sender, "reset", p, scope + " refund=" + refund);
        return Command.SINGLE_SUCCESS;
    }

    private void done(
            CommandContext<CommandSourceStack> ctx, String action, Player target, String detail) {
        api.messages().send(ctx.getSource().getSender(), "jobs.admin.done");
        log(ctx.getSource().getSender(), action, target, detail);
    }

    private void log(CommandSender sender, String action, Player target, String detail) {
        String admin = sender instanceof Player p ? p.getUniqueId().toString() : "CONSOLE";
        String targetId = target.getUniqueId().toString();
        var _ =
                api.database()
                        .asyncVoid(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "INSERT INTO admin_log (admin, action, target, detail) VALUES (?, ?, ?, ?)")) {
                                        ps.setString(1, admin);
                                        ps.setString(2, "jobs." + action);
                                        ps.setString(3, targetId);
                                        ps.setString(4, detail);
                                        ps.executeUpdate();
                                    }
                                });
    }

    private static RequiredArgumentBuilder<CommandSourceStack, PlayerSelectorArgumentResolver>
            target() {
        return Commands.argument("target", ArgumentTypes.player());
    }

    private static Player player(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        return ctx.getArgument("target", PlayerSelectorArgumentResolver.class)
                .resolve(ctx.getSource())
                .getFirst();
    }
}
