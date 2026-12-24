package wiki.creeper.harbor.jobs.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.service.CapstoneService;
import wiki.creeper.harbor.jobs.service.JobsManager;

/** Player queries use the current snapshot. Purchases go through the same dialog as the tree. */
record JobPlayerCommands(
        HarborApi api, JobsManager jobs, SkillMenu menu, CapstoneService capstones) {
    private static final int MATCH_LIMIT = 8;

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
        commands.register(
                action("기술", guide::show)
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
                        .then(action("도움말", p -> api.messages().send(p, "jobs.commands.help")))
                        .then(action("목록", this::list))
                        .then(action("기술", guide::show))
                        .then(action("숙련", guide::show))
                        .then(details)
                        .then(action("효과", effects))
                        .then(action("경험치", this::experience))
                        .then(action("관리", this::management))
                        .then(action("스킬", p -> menu.open(p, 0)))
                        .then(action("전직", p -> p.performCommand("전직")))
                        .then(action("궁극기", capstones::describe))
                        .build(),
                "직업 정보",
                List.of());
        commands.register(
                action("스킬", p -> menu.open(p, 0))
                        .then(action("보유", this::learned))
                        .then(action("추천", this::recommend))
                        .then(action("기술", guide::show))
                        .then(action("포인트", this::points))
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

    private void list(Player player) {
        for (JobLine line : JobLine.values()) {
            jobs.lineDef(line)
                    .ifPresent(
                            def ->
                                    player.sendMessage(
                                            api.messages()
                                                    .get(
                                                            "jobs.commands.line",
                                                            Placeholder.unparsed(
                                                                    "line", label(line)),
                                                            Placeholder.unparsed(
                                                                    "second", def.name(2)),
                                                            Placeholder.component(
                                                                    "focus",
                                                                    api.messages()
                                                                            .get(
                                                                                    "jobs.technique."
                                                                                            + line
                                                                                                    .key()
                                                                                            + ".focus")),
                                                            Placeholder.unparsed(
                                                                    "third", def.name(3)))
                                                    .clickEvent(
                                                            ClickEvent.runCommand(
                                                                    "/직업 정보 " + label(line)))));
        }
        api.messages().send(player, "jobs.commands.line_hint");
    }

    private void describe(Player player, JobLine line) {
        var def = jobs.lineDef(line).orElse(null);
        if (def == null) {
            api.messages().send(player, "jobs.commands.missing");
            return;
        }
        api.messages().send(player, "jobs.select.description." + line.key());
        api.messages().send(player, "jobs.technique.trials");
        for (int tier : List.of(2, 3)) {
            var target = JobTier.of(tier);
            api.messages()
                    .send(
                            player,
                            "jobs.commands.requirements",
                            Placeholder.unparsed("job", def.name(tier)),
                            Placeholder.unparsed(
                                    "level", String.valueOf(jobs.balance().advanceLevel(target))),
                            Placeholder.unparsed(
                                    "cost", String.valueOf(jobs.balance().advanceCost(target))));
            passives(api, player, def, tier);
        }
        new TechniqueGuide(api, jobs).preview(player, line);
        var cap = def.capstone();
        if (cap != null) {
            var node = jobs.nodes().get(cap.node());
            if (node != null)
                api.messages()
                        .send(
                                player,
                                "jobs.commands.ultimate",
                                Placeholder.unparsed("name", node.name()),
                                Placeholder.unparsed(
                                        "required",
                                        String.valueOf(jobs.balance().capstoneRequires())),
                                Placeholder.unparsed("cost", String.valueOf(node.cost())));
        }
    }

    static void passives(HarborApi api, Player player, JobLineDef def, int tier) {
        var totals = new LinkedHashMap<StatKey, Double>();
        for (var passive : def.passives()) {
            if (passive.tier() <= tier) totals.merge(passive.stat(), passive.value(), Double::sum);
        }
        totals.forEach(
                (stat, value) -> {
                    var display =
                            SkillEffectText.of(
                                    new SkillNode.Effect(stat, Modifier.Op.ADD, value), stat.key());
                    api.messages()
                            .send(
                                    player,
                                    "jobs.info.passive",
                                    Placeholder.unparsed("job", def.name(tier)),
                                    Placeholder.unparsed("stat", display.label()),
                                    Placeholder.unparsed("amount", display.value()));
                });
    }

    private void recommend(Player player) {
        var hp = api.players().get(player);
        var data = jobs.data(hp);
        var msg = api.messages();
        var track =
                jobs.techniques().specialty(hp).orElse(wiki.creeper.harbor.jobs.api.Practice.ROD);
        msg.send(player, "jobs.technique." + track.key() + ".route");
        var nodes = jobs.nodes().values();
        for (var target : List.of(InvestResult.OK, InvestResult.NOT_ENOUGH_MULBINEUL)) {
            for (var kind :
                    List.of(
                            SkillNode.Kind.CAPSTONE,
                            SkillNode.Kind.LINE_THIRD,
                            SkillNode.Kind.LINE_SECOND,
                            SkillNode.Kind.COMMON)) {
                var picks =
                        nodes.stream()
                                .filter(
                                        n ->
                                                n.kind() == kind
                                                        && (kind == SkillNode.Kind.COMMON
                                                                || hp.jobLine()
                                                                        .filter(l -> l == n.line())
                                                                        .isPresent()))
                                .filter(n -> jobs.checkInvest(hp, n.id()) == target)
                                .sorted(
                                        Comparator.comparingInt((SkillNode n) -> data.rank(n.id()))
                                                .thenComparing(
                                                        Comparator.comparingInt(SkillNode::tier)
                                                                .reversed())
                                                .thenComparingInt(SkillNode::cost)
                                                .thenComparing(SkillNode::name))
                                .toList();
                if (picks.isEmpty()) continue;
                msg.send(
                        player,
                        "jobs.technique.pick",
                        Placeholder.unparsed(
                                "points", String.valueOf(jobs.skillPoints(hp.uuid()))));
                picks.stream()
                        .limit(2)
                        .forEach(
                                n -> {
                                    summary(player, n);
                                    msg.send(player, SkillMenu.tip(n));
                                });
                return;
            }
        }
        msg.send(player, "jobs.technique.complete");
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
        msg.send(
                player,
                "jobs.commands.reset",
                Placeholder.unparsed(
                        "cost", String.valueOf(data.freeResetUsed() ? b.commonResetCost() : 0)),
                Placeholder.unparsed(
                        "amount",
                        String.valueOf(
                                jobs.pointsIn(data, n -> n.kind() == SkillNode.Kind.COMMON))));
        if (hp.jobTier() == JobTier.FIRST) {
            msg.send(player, "jobs.npc.change_line_tier");
        } else {
            long spent = jobs.pointsIn(data, n -> n.kind() != SkillNode.Kind.COMMON);
            msg.send(
                    player,
                    "jobs.commands.change",
                    Placeholder.unparsed("cost", String.valueOf(b.lineChangeCost(hp.jobTier()))),
                    Placeholder.unparsed(
                            "amount", String.valueOf((long) Math.floor(spent * b.refundRatio()))),
                    Placeholder.unparsed("days", String.valueOf(b.lineChangeCooldownDays())));
            if (!jobs.lineChangeBlocked(player)) msg.send(player, "jobs.commands.ready");
        }
        msg.send(player, "jobs.info.manage");
    }

    private void learned(Player player) {
        var hp = api.players().get(player);
        var data = jobs.data(hp);
        var owned =
                jobs.nodes().values().stream()
                        .filter(n -> data.rank(n.id()) > 0)
                        .sorted(
                                Comparator.comparing(SkillNode::tree)
                                        .thenComparing(SkillNode::name))
                        .toList();
        if (owned.isEmpty()) {
            api.messages().send(player, "jobs.commands.empty");
            return;
        }
        for (var node : owned) summary(player, node);
    }

    private LiteralArgumentBuilder<CommandSourceStack> skillCommand(String name, boolean invest) {
        return action(name, p -> api.messages().send(p, "jobs.commands.usage"))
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
                                                search(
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

    private void summary(Player player, SkillNode node) {
        var hp = api.players().get(player);
        player.sendMessage(
                api.messages()
                        .get(
                                "jobs.commands.skill",
                                Placeholder.unparsed("name", node.name()),
                                Placeholder.unparsed("tree", menu.branchName(node)),
                                Placeholder.unparsed(
                                        "rank", String.valueOf(jobs.data(hp).rank(node.id()))),
                                Placeholder.unparsed("max", String.valueOf(node.maxRank())),
                                Placeholder.unparsed("cost", String.valueOf(node.cost())))
                        .clickEvent(ClickEvent.runCommand("/스킬 검색 " + node.name())));
    }

    private void search(Player player, String query, boolean invest) {
        var found = matches(jobs.nodes().values(), query);
        var exact = exact(found, query);
        var msg = api.messages();
        if (found.isEmpty() || query.isBlank()) {
            msg.send(player, "jobs.invest.unknown_node");
            return;
        }
        if (exact.size() != 1 && (invest || found.size() > 1)) {
            found.stream().limit(MATCH_LIMIT).forEach(n -> summary(player, n));
            msg.send(
                    player,
                    "jobs.commands.refine",
                    Placeholder.unparsed("count", String.valueOf(found.size())));
            return;
        }
        var node = exact.isEmpty() ? found.getFirst() : exact.getFirst();
        if (invest) {
            menu.confirmByName(player, node);
            return;
        }
        summary(player, node);
        msg.send(player, SkillMenu.tip(node));
        menu.gate(api.players().get(player), node).ifPresent(player::sendMessage);
        for (var effect : node.effects()) {
            var text = SkillEffectText.of(effect, node.name());
            msg.send(
                    player,
                    "jobs.skill.lore.effect",
                    Placeholder.unparsed("stat", text.label()),
                    Placeholder.unparsed("value", text.value()));
        }
        if (node.isActive())
            msg.send(
                    player,
                    "jobs.skill.lore.active",
                    Placeholder.unparsed("minutes", String.valueOf(node.cooldown() / 60)));
        var check = jobs.checkInvest(api.players().get(player), node.id());
        if (check == InvestResult.OK) {
            player.sendMessage(
                    msg.get("jobs.commands.invest", Placeholder.unparsed("name", node.name()))
                            .clickEvent(ClickEvent.suggestCommand("/스킬 투자 " + node.name())));
        } else if (check != InvestResult.TIER_LOCKED && check != InvestResult.JOB_LOCKED)
            msg.send(player, check.messageKey());
    }
}
