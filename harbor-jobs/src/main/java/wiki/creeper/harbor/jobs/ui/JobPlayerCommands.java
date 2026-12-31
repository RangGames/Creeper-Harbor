package wiki.creeper.harbor.jobs.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.service.CapstoneService;
import wiki.creeper.harbor.jobs.service.JobsManager;
import wiki.creeper.harbor.jobs.service.SkillResets;

/** Player queries use the current snapshot. Purchases go through the same dialog as the tree. */
record JobPlayerCommands(
        HarborApi api, JobsManager jobs, SkillMenu menu, CapstoneService capstones) {

    private static LiteralArgumentBuilder<CommandSourceStack> action(
            String name, Consumer<Player> handler) {
        return Commands.literal(name)
                .requires(src -> src.getExecutor() instanceof Player)
                .executes(
                        ctx -> {
                            if (ctx.getSource().getExecutor() instanceof Player player)
                                handler.accept(player);
                            return Command.SINGLE_SUCCESS;
                        });
    }

    void register(Commands commands, Consumer<Player> info, Consumer<Player> effects) {
        var guide = new TechniqueGuide(api, jobs);
        var skills = new SkillGuide(api, jobs, menu);
        commands.register(
                action("기술", guide::show)
                        .then(action("확인", guide::show))
                        .then(action("공통", player -> jobs.techniques().activate(player, true)))
                        .then(action("전용", player -> jobs.techniques().activate(player, false)))
                        .build(),
                "직업 기술과 숙련도",
                List.of());
        var details = action("정보", info);
        for (JobLine line : JobLine.values()) {
            details.then(action(label(line), p -> describe(p, line)));
        }
        commands.register(
                action("직업", info)
                        .then(action("도움말", this::help))
                        .then(action("목록", this::list))
                        .then(action("기술", guide::show))
                        .then(action("숙련", guide::show))
                        .then(details)
                        .then(action("효과", effects))
                        .then(action("경험치", this::experience))
                        .then(action("관리", this::management))
                        .then(action("스킬", p -> menu.open(p, 0)))
                        .then(action("전직", this::advancement))
                        .then(action("궁극기", capstones::describe))
                        .build(),
                "직업 정보",
                List.of());
        commands.register(
                action("스킬", p -> menu.open(p, 0))
                        .then(action("보유", skills::learned))
                        .then(action("기술", guide::show))
                        .then(action("포인트", this::points))
                        .then(action("비교", skills::compare))
                        .then(skillCommand("검색", false))
                        .then(skillCommand("투자", true))
                        .build(),
                "스킬 트리",
                List.of());
        commands.register(action("물비늘", this::points).build(), "물비늘 보유 및 투자 현황", List.of());
        commands.register(
                action("궁극기", capstones::use).then(action("확인", capstones::describe)).build(),
                "직업 궁극기 사용 및 확인",
                List.of());
    }

    static String label(JobLine line) {
        return switch (line) {
            case EXPLORE -> "탐험";
            case COLLECT -> "수집";
            case PRODUCE -> "생산";
            case ECONOMY -> "경제";
        };
    }

    void help(Player player) {
        var screen = new JobDialog(api, player);
        screen.command("techniques", "기술");
        screen.command("effects", "직업 효과");
        screen.command("lines", "직업 목록");
        screen.command("advance", "직업 전직");
        screen.command("tree", "스킬");
        screen.command("learned", "스킬 보유");
        screen.command("search", "스킬 검색");
        screen.command("compare", "스킬 비교");
        screen.command("points", "물비늘");
        screen.command("management", "직업 관리");
        screen.command("ultimate", "궁극기 확인");
        screen.home();
        screen.show("help", List.of(screen.text("help_hint")));
    }

    private void list(Player player) {
        var screen = new JobDialog(api, player);
        var rows = new ArrayList<Component>();
        for (JobLine line : JobLine.values()) {
            var def = jobs.lineDef(line).orElse(null);
            if (def == null) continue;
            if (!rows.isEmpty()) rows.add(Component.empty());
            var focus = api.messages().get("jobs.technique." + line.key() + ".focus");
            rows.add(
                    api.messages()
                            .get(
                                    "jobs.commands.line",
                                    Placeholder.unparsed("line", label(line)),
                                    Placeholder.unparsed("second", def.name(2)),
                                    Placeholder.unparsed("third", def.name(3)),
                                    Placeholder.component("focus", focus)));
            screen.menu()
                    .add(
                            screen.text("branch", JobDialog.value("line", label(line))),
                            focus,
                            () -> describe(player, line));
        }
        if (rows.isEmpty()) rows.add(api.messages().get("jobs.commands.missing"));
        screen.command("advance", "직업 전직");
        screen.home();
        screen.show("lines", rows);
    }

    private void describe(Player player, JobLine line) {
        var def = jobs.lineDef(line).orElse(null);
        if (def == null) {
            list(player);
            return;
        }
        var screen = new JobDialog(api, player);
        var msg = api.messages();
        var rows = new ArrayList<Component>();
        rows.add(msg.get("jobs.select.description." + line.key()));
        rows.add(msg.get("jobs.technique.trials"));
        for (int tier : List.of(2, 3)) {
            rows.add(Component.empty());
            var target = JobTier.of(tier);
            rows.add(
                    msg.get(
                            "jobs.commands.requirements",
                            JobDialog.value("job", def.name(tier)),
                            JobDialog.value("level", jobs.balance().advanceLevel(target)),
                            JobDialog.value("cost", jobs.balance().advanceCost(target))));
            passives(api, rows, def, tier);
        }
        rows.add(Component.empty());
        new TechniqueGuide(api, jobs).preview(rows, line);
        var cap = def.capstone();
        if (cap != null) {
            var node = jobs.nodes().get(cap.node());
            if (node != null)
                rows.add(
                        msg.get(
                                "jobs.commands.ultimate",
                                JobDialog.value("name", node.name()),
                                JobDialog.value("required", jobs.balance().capstoneRequires()),
                                JobDialog.value("cost", node.cost())));
        }
        screen.command("lines", "직업 목록");
        screen.command("advance", "직업 전직");
        screen.command("techniques", "기술");
        screen.home();
        screen.menu().show(screen.text("branch", JobDialog.value("line", label(line))), rows, 2);
    }

    static void passives(HarborApi api, List<Component> rows, JobLineDef def, int tier) {
        var totals = new LinkedHashMap<StatKey, Double>();
        for (var passive : def.passives()) {
            if (passive.tier() <= tier) totals.merge(passive.stat(), passive.value(), Double::sum);
        }
        totals.forEach(
                (stat, value) -> {
                    var display =
                            SkillEffectText.of(
                                    new SkillNode.Effect(stat, Modifier.Op.ADD, value),
                                    api.messages().plainText("display_fallback.stat"));
                    rows.add(
                            api.messages()
                                    .get(
                                            "jobs.info.passive",
                                            JobDialog.value("job", def.name(tier)),
                                            JobDialog.value("stat", display.label()),
                                            JobDialog.value("amount", display.value())));
                });
    }

    private void experience(Player player) {
        var hp = api.players().get(player);
        var state = jobs.state(hp.uuid());
        var msg = api.messages();
        if (state.level() >= jobs.curve().maxLevel()) {
            msg.send(
                    player,
                    "jobs.commands.max",
                    Placeholder.unparsed("level", String.valueOf(state.level())));
        } else if (state.level() >= state.levelCap()) {
            msg.send(
                    player,
                    "jobs.commands.waiting",
                    Placeholder.unparsed("level", String.valueOf(state.level())),
                    Placeholder.unparsed("stored", String.valueOf(jobs.data(hp).overflowExp())),
                    Placeholder.unparsed(
                            "limit", String.valueOf(jobs.curve().need(state.level()))));
        } else if (state.nextLevelExp() == 0) {
            msg.send(player, "jobs.commands.first");
        } else {
            msg.send(
                    player,
                    "jobs.commands.exp",
                    Placeholder.unparsed("level", String.valueOf(state.level())),
                    Placeholder.unparsed("exp", String.valueOf(state.exp())),
                    Placeholder.unparsed("need", String.valueOf(state.nextLevelExp())),
                    Placeholder.unparsed(
                            "left",
                            String.valueOf(Math.max(0, state.nextLevelExp() - state.exp()))));
        }
    }

    private void points(Player player) {
        var hp = api.players().get(player);
        var data = jobs.data(hp);
        var line = hp.jobLine().orElse(null);
        api.messages()
                .send(
                        player,
                        "jobs.commands.points",
                        Placeholder.unparsed(
                                "balance", String.valueOf(jobs.skillPoints(hp.uuid()))),
                        Placeholder.unparsed(
                                "common",
                                String.valueOf(
                                        jobs.pointsIn(
                                                data, n -> n.kind() == SkillNode.Kind.COMMON))),
                        Placeholder.unparsed(
                                "own",
                                String.valueOf(
                                        jobs.pointsIn(
                                                data, n -> n.line() != null && n.line() == line))),
                        Placeholder.unparsed(
                                "other",
                                String.valueOf(
                                        jobs.pointsIn(
                                                data, n -> n.line() != null && n.line() != line))),
                        Placeholder.unparsed(
                                "limit", String.valueOf(jobs.balance().otherLineLimit())));
    }

    private void management(Player player) {
        var hp = api.players().get(player);
        var data = jobs.data(hp);
        var b = jobs.balance();
        var msg = api.messages();
        var screen = new JobDialog(api, player);
        var rows = new ArrayList<Component>();
        rows.add(
                msg.get(
                        "jobs.commands.reset",
                        JobDialog.value("cost", data.freeResetUsed() ? b.commonResetCost() : 0),
                        JobDialog.value(
                                "amount",
                                jobs.pointsIn(data, n -> n.kind() == SkillNode.Kind.COMMON))));
        if (hp.jobTier() == JobTier.FIRST) {
            rows.add(msg.get("jobs.npc.change_line_tier"));
        } else {
            long spent = jobs.pointsIn(data, n -> n.kind() != SkillNode.Kind.COMMON);
            rows.add(
                    msg.get(
                            "jobs.commands.change",
                            JobDialog.value("cost", b.lineChangeCost(hp.jobTier())),
                            JobDialog.value("amount", (long) Math.floor(spent * b.refundRatio())),
                            JobDialog.value("days", b.lineChangeCooldownDays())));
            rows.add(SkillResets.changeStatus(jobs, data));
        }
        rows.add(msg.get("jobs.info.manage"));
        screen.command("lines", "직업 목록");
        screen.command("tree", "스킬");
        screen.command("learned", "스킬 보유");
        screen.home();
        screen.show("management", rows);
    }

    private LiteralArgumentBuilder<CommandSourceStack> skillCommand(String name, boolean invest) {
        var skills = new SkillGuide(api, jobs, menu);
        return action(name, p -> skills.prompt(p, invest, "", () -> menu.open(p, 0)))
                .then(
                        Commands.argument("skill", StringArgumentType.greedyString())
                                .suggests(
                                        (ctx, builder) -> {
                                            var query = builder.getRemaining();
                                            for (var skill : matches(jobs.nodes().values(), query))
                                                builder.suggest(skill.name());
                                            return builder.buildFuture();
                                        })
                                .executes(
                                        ctx -> {
                                            if (ctx.getSource().getExecutor()
                                                    instanceof Player player)
                                                skills.search(
                                                        player,
                                                        StringArgumentType.getString(ctx, "skill"),
                                                        invest);
                                            return Command.SINGLE_SUCCESS;
                                        }));
    }

    private static String normalize(String name) {
        return name.replace(" ", "").toLowerCase(Locale.ROOT);
    }

    static List<SkillNode> matches(Collection<SkillNode> skills, String query) {
        String key = normalize(query);
        return skills.stream()
                .filter(n -> normalize(n.name()).contains(key))
                .sorted(Comparator.comparing(SkillNode::name))
                .toList();
    }

    static List<SkillNode> exact(List<SkillNode> matches, String query) {
        String key = normalize(query);
        return matches.stream().filter(n -> normalize(n.name()).equals(key)).toList();
    }

    private void advancement(Player player) {
        if (Bukkit.getCommandMap().getCommand("전직") == null) {
            var screen = new JobDialog(api, player);
            screen.command("lobby", "로비");
            screen.command("lines", "직업 목록");
            screen.home();
            screen.show("advance", List.of(screen.text("away")));
            return;
        }
        if (!player.hasPermission("harbor.quest") || !player.performCommand("전직")) {
            api.messages().send(player, "jobs.commands.advancement_unavailable");
        }
    }
}
