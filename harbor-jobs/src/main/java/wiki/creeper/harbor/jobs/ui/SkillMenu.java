package wiki.creeper.harbor.jobs.ui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.service.JobsManager;

/** Two skill cards per tier. Every investment uses the same checked confirmation dialog. */
public final class SkillMenu {

    private final HarborApi api;
    private final JobsManager jobs;

    public SkillMenu(HarborApi api, JobsManager jobs) {
        this.api = api;
        this.jobs = jobs;
    }

    private List<Branch> branches(HarborPlayer hp) {
        return branches(jobs.nodes().values(), hp.jobLine().orElse(null), hp.jobTier().level());
    }

    static List<Branch> branches(
            java.util.Collection<SkillNode> skills,
            @org.jspecify.annotations.Nullable JobLine line,
            int tier) {
        List<SkillNode> visible =
                skills.stream()
                        .filter(
                                n ->
                                        switch (n.kind()) {
                                            case COMMON -> true;
                                            case LINE_SECOND ->
                                                    line != null
                                                            && (tier >= 3
                                                                    || (tier == 2
                                                                            && line == n.line()));
                                            case LINE_THIRD, CAPSTONE ->
                                                    tier >= 3 && line != null && line == n.line();
                                        })
                        .sorted(
                                Comparator.comparing(
                                                (SkillNode n) ->
                                                        n.line() != null && n.line() != line)
                                        .thenComparing(SkillNode::kind)
                                        .thenComparing(SkillNode::tree)
                                        .thenComparingInt(SkillNode::tier)
                                        .thenComparing(n -> n.id().toString()))
                        .toList();
        var groups =
                visible.stream()
                        .collect(
                                Collectors.groupingBy(
                                        SkillNode::tree, LinkedHashMap::new, Collectors.toList()));
        List<Branch> branches = new ArrayList<>();
        groups.forEach(
                (tree, nodes) -> {
                    var levels = nodes.stream().collect(Collectors.groupingBy(SkillNode::tier));
                    int width = levels.values().stream().mapToInt(List::size).max().orElse(0);
                    for (int offset = 0; offset < width; offset += 2) {
                        branches.add(new Branch(nodes.getFirst(), levels, offset));
                    }
                });
        return branches;
    }

    void confirmByName(Player player, SkillNode node) {
        confirmByName(player, node, null);
    }

    void confirmByName(Player player, SkillNode node, @Nullable Runnable cancelled) {
        if (!node.equals(jobs.nodes().get(node.id()))) {
            api.messages().send(player, "jobs.invest.changed");
            if (cancelled != null) cancelled.run();
            return;
        }
        List<Branch> branches = branches(api.players().get(player));
        for (int i = 0; i < branches.size(); i++) {
            Branch branch = branches.get(i);
            int index = branch.levels().getOrDefault(node.tier(), List.of()).indexOf(node);
            if (index >= branch.offset() && index < branch.offset() + 2) {
                confirm(player, node, i, cancelled);
                return;
            }
        }
        api.messages().send(player, InvestResult.JOB_LOCKED.messageKey());
    }

    public void open(Player player, int page) {
        HarborPlayer hp = api.players().get(player);
        var msg = api.messages();
        var data = jobs.data(hp);
        List<Branch> branches = branches(hp);
        if (branches.isEmpty()) {
            msg.send(player, "jobs.panel.empty");
            return;
        }
        int current = Math.clamp(page, 0, branches.size() - 1);
        var branch = branches.get(current);
        int right = Math.max(1, current);
        int next = (current + 1) % branches.size();
        String leftLabel = branchName(branches.getFirst().sample());
        String rightLabel =
                branches.size() == 1 ? "전직 후 해금" : branchName(branches.get(right).sample());
        var node = branch.sample();
        boolean ultimate = node.kind() == SkillNode.Kind.CAPSTONE;
        long paid =
                jobs.pointsIn(
                        data,
                        n ->
                                n.line() == node.line()
                                        && (ultimate
                                                ? n.kind() == SkillNode.Kind.LINE_THIRD
                                                : n.tree().equals(node.tree())));
        int unlock = 0;
        long required = 0;
        if (ultimate) {
            unlock = 3;
            required = jobs.balance().capstoneRequires();
        } else {
            for (int t = 2; t <= 3; t++) {
                int threshold =
                        Math.max(
                                jobs.balance().tierPoints(t),
                                branch.levels().getOrDefault(t, List.of()).stream()
                                        .mapToInt(SkillNode::pointsInTree)
                                        .min()
                                        .orElse(0));
                if (branch.levels().containsKey(t) && paid < threshold) {
                    unlock = t - 1;
                    required = threshold;
                    break;
                }
            }
        }
        long balance = jobs.skillPoints(hp.uuid());
        var art =
                JobArt.tree(
                        leftLabel,
                        rightLabel,
                        current != 0,
                        branches.size() == 1 ? 2 : next == 0 ? 1 : 0,
                        balance,
                        unlock,
                        paid,
                        required);
        for (int tier = 1; tier <= 3; tier++) {
            List<SkillNode> row = branch.row(tier);
            if (row.isEmpty()) continue;
            boolean allLocked = true;
            for (int i = 0; i < row.size(); i++) {
                var skill = row.get(i);
                int rank = data.rank(skill.id());
                boolean locked =
                        rank == 0
                                && switch (jobs.checkInvest(hp, skill.id())) {
                                    case TIER_LOCKED, JOB_LOCKED, REQUIRES_NODES -> true;
                                    default -> false;
                                };
                allLocked &= locked;
                art.card(tier, i, skill.name(), rank, skill.maxRank(), locked);
            }
            art.tier(tier, allLocked);
        }
        JobPanel menu = new JobPanel(art);
        menu.onBack(() -> open(player, current));
        for (int i = 0; i < 2; i++) {
            int slot = i * 5;
            int target = i == 0 ? 0 : right;
            if (target >= branches.size()) {
                menu.command(
                        player,
                        slot,
                        4,
                        1,
                        MenuIcons.of(Material.COMPASS, msg.get("jobs.panel.locked"), List.of()),
                        "직업 전직");
                continue;
            }
            var label = i == 0 ? leftLabel : rightLabel;
            var tip =
                    msg.get(
                            "jobs.panel.current",
                            Placeholder.unparsed("page", String.valueOf(target + 1)),
                            Placeholder.unparsed("pages", String.valueOf(branches.size())));
            menu.area(
                    slot,
                    4,
                    1,
                    MenuIcons.of(
                            Material.BOOK,
                            Component.text(label),
                            target == current ? List.of(tip) : List.of()),
                    target == current
                            ? null
                            : e -> menu.afterClick(player, () -> open(player, target)));
        }
        for (int tier = 1; tier <= 3; tier++) {
            List<SkillNode> row = branch.row(tier);
            for (int i = 0; i < row.size(); i++) {
                var skill = row.get(i);
                menu.area(
                        tier * 9 + 1 + i * 4,
                        4,
                        1,
                        icon(hp, skill),
                        e -> menu.afterClick(player, () -> confirm(player, skill, current, null)));
            }
        }
        menu.command(
                player,
                36,
                9,
                1,
                MenuIcons.of(
                        Material.NAUTILUS_SHELL,
                        msg.get(
                                "jobs.panel.points",
                                Placeholder.unparsed("amount", String.valueOf(balance))),
                        List.of(
                                msg.get(
                                        "jobs.panel.progress",
                                        Placeholder.unparsed("amount", String.valueOf(paid))))),
                "물비늘");
        menu.area(
                45,
                3,
                1,
                MenuIcons.of(Material.WRITABLE_BOOK, msg.get("jobs.panel.back"), List.of()),
                e -> menu.afterClick(player, () -> player.performCommand("직업")));
        menu.command(
                player,
                48,
                3,
                1,
                MenuIcons.of(
                        Material.BOOK,
                        msg.get(
                                "jobs.panel.learned",
                                Placeholder.unparsed(
                                        "amount",
                                        String.valueOf(
                                                jobs.nodes().values().stream()
                                                        .filter(n -> data.rank(n.id()) > 0)
                                                        .count()))),
                        List.of()),
                "스킬 보유");
        if (branches.size() == 1) {
            menu.command(
                    player,
                    51,
                    3,
                    1,
                    MenuIcons.of(Material.COMPASS, msg.get("jobs.panel.next"), List.of()),
                    "직업 전직");
        } else {
            menu.area(
                    51,
                    3,
                    1,
                    MenuIcons.of(
                            Material.ARROW,
                            msg.get(
                                    "jobs.panel.nav",
                                    Placeholder.unparsed(
                                            "name", branchName(branches.get(next).sample()))),
                            List.of()),
                    e -> menu.afterClick(player, () -> open(player, next)));
        }
        menu.guide(GuideTopic.SKILLS).open(player);
    }

    record Branch(SkillNode sample, java.util.Map<Integer, List<SkillNode>> levels, int offset) {
        List<SkillNode> row(int tier) {
            var row = levels.getOrDefault(tier, List.of());
            return row.subList(Math.min(offset, row.size()), Math.min(offset + 2, row.size()));
        }
    }

    String branchName(SkillNode node) {
        return switch (node.kind()) {
            case COMMON -> "공통 기술";
            case CAPSTONE -> "궁극기";
            case LINE_SECOND, LINE_THIRD -> {
                int tier = node.kind() == SkillNode.Kind.LINE_SECOND ? 2 : 3;
                yield jobs.lineDef(node.line()).map(def -> def.name(tier)).orElse("직업 기술");
            }
        };
    }

    static String tip(SkillNode node) {
        return "jobs.skill.tip." + node.id().id().name();
    }

    java.util.Optional<Component> gate(HarborPlayer hp, SkillNode node) {
        var check = jobs.checkInvest(hp, node.id());
        boolean ultimate = node.kind() == SkillNode.Kind.CAPSTONE;
        if (check != InvestResult.TIER_LOCKED && check != InvestResult.JOB_LOCKED) {
            return java.util.Optional.empty();
        }
        var msg = api.messages();
        if (check == InvestResult.JOB_LOCKED && !ultimate) {
            if (node.kind() == SkillNode.Kind.LINE_SECOND && hp.jobTier().level() == 3) {
                long other =
                        jobs.pointsIn(
                                jobs.data(hp),
                                n ->
                                        n.kind() == SkillNode.Kind.LINE_SECOND
                                                && n.line() != hp.jobLine().orElse(null));
                return java.util.Optional.of(
                        msg.get(
                                "jobs.technique.other",
                                Placeholder.unparsed("paid", String.valueOf(other)),
                                Placeholder.unparsed(
                                        "limit", String.valueOf(jobs.balance().otherLineLimit()))));
            }
            return java.util.Optional.of(
                    msg.get(
                            "jobs.technique.branch",
                            Placeholder.unparsed("job", branchName(node))));
        }
        if (ultimate && (hp.jobTier().level() < 3 || node.line() != hp.jobLine().orElse(null))) {
            return jobs.lineDef(node.line())
                    .map(
                            def ->
                                    msg.get(
                                            "jobs.technique.branch",
                                            Placeholder.unparsed("job", def.name(3))));
        }
        long paid =
                jobs.pointsIn(
                        jobs.data(hp),
                        n ->
                                n.line() == node.line()
                                        && (ultimate
                                                ? n.kind() == SkillNode.Kind.LINE_THIRD
                                                : n.tree().equals(node.tree())));
        long required =
                ultimate
                        ? jobs.balance().capstoneRequires()
                        : Math.max(jobs.balance().tierPoints(node.tier()), node.pointsInTree());
        return java.util.Optional.of(
                msg.get(
                        ultimate ? "jobs.capstone.requirements" : "jobs.invest.tree_points",
                        Placeholder.unparsed("paid", String.valueOf(paid)),
                        Placeholder.unparsed("required", String.valueOf(required))));
    }

    private ItemStack icon(HarborPlayer hp, SkillNode node) {
        JobsData data = jobs.data(hp);
        int rank = data.rank(node.id());
        InvestResult check = jobs.checkInvest(hp, node.id());
        Material material = Material.BOOK;
        MessageService msg = api.messages();
        List<Component> lore = new ArrayList<>();
        lore.add(
                msg.get(
                        "jobs.skill.lore.rank",
                        Placeholder.unparsed("rank", String.valueOf(rank)),
                        Placeholder.unparsed("max", String.valueOf(node.maxRank())),
                        Placeholder.unparsed("cost", String.valueOf(node.cost())),
                        Placeholder.unparsed("tree", branchName(node)),
                        Placeholder.unparsed("tier", String.valueOf(node.tier()))));
        for (SkillNode.Effect effect : node.effects()) {
            SkillEffectText text = SkillEffectText.of(effect, node.name());
            lore.add(
                    msg.get(
                            "jobs.skill.lore.effect",
                            Placeholder.unparsed("stat", text.label()),
                            Placeholder.unparsed("value", text.value())));
        }
        lore.add(msg.get(tip(node)));
        if (node.isActive()) {
            lore.add(
                    msg.get(
                            "jobs.skill.lore.active",
                            Placeholder.unparsed("minutes", String.valueOf(node.cooldown() / 60))));
        }
        if (check != InvestResult.OK && rank < node.maxRank()) {
            lore.add(gate(hp, node).orElseGet(() -> msg.get(check.messageKey())));
        }
        if (check == InvestResult.OK) {
            lore.add(Component.empty());
            lore.add(msg.get("jobs.skill.lore.invest_hint"));
        }
        ItemStack stack = named(material, Component.text(node.name()));
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        lore.stream()
                                .map(
                                        c ->
                                                c.decorationIfAbsent(
                                                        TextDecoration.ITALIC,
                                                        TextDecoration.State.FALSE))
                                .toList()));
        return stack;
    }

    private void confirm(Player player, SkillNode node, int page, @Nullable Runnable cancelled) {
        if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return;
        if (!node.equals(jobs.nodes().get(node.id()))) {
            api.messages().send(player, "jobs.invest.changed");
            open(player, page);
            return;
        }
        InvestResult check = jobs.checkInvest(api.players().get(player), node.id());
        if (check != InvestResult.OK) {
            if (node.kind() == SkillNode.Kind.CAPSTONE
                    && (check == InvestResult.JOB_LOCKED || check == InvestResult.MAX_RANK)) {
                player.performCommand("궁극기 확인");
            } else if (check == InvestResult.TIER_LOCKED) {
                var hp = api.players().get(player);
                long paid =
                        jobs.pointsIn(
                                jobs.data(hp),
                                n -> n.tree().equals(node.tree()) && n.line() == node.line());
                api.messages()
                        .send(
                                player,
                                "jobs.invest.tree_points",
                                Placeholder.unparsed("paid", String.valueOf(paid)),
                                Placeholder.unparsed(
                                        "required",
                                        String.valueOf(
                                                Math.max(
                                                        jobs.balance().tierPoints(node.tier()),
                                                        node.pointsInTree()))));
            } else {
                api.messages().send(player, check.messageKey());
            }
            return;
        }
        MessageService msg = api.messages();
        int rank = jobs.data(api.players().get(player)).rank(node.id());
        player.closeInventory();
        api.dialogs()
                .afterRegistration()
                .confirm(
                        player,
                        Component.text(node.name()),
                        List.of(
                                msg.get(
                                        "jobs.commands.skill",
                                        JobDialog.value("name", node.name()),
                                        JobDialog.value("tree", branchName(node)),
                                        JobDialog.value("rank", rank),
                                        JobDialog.value("max", node.maxRank()),
                                        JobDialog.value("cost", node.cost())),
                                msg.get(
                                        "jobs.skill.confirm",
                                        Placeholder.unparsed("cost", String.valueOf(node.cost())))),
                        msg.get("jobs.skill.yes"),
                        msg.get("jobs.skill.no"),
                        ok -> {
                            if (!player.isOnline() || api.players().frozen(player.getUniqueId()))
                                return;
                            if (!ok) {
                                if (cancelled != null) cancelled.run();
                                else open(player, page);
                                return;
                            }
                            if (!node.equals(jobs.nodes().get(node.id()))
                                    || rank
                                            != jobs.data(api.players().get(player))
                                                    .rank(node.id())) {
                                msg.send(player, "jobs.invest.changed");
                                open(player, page);
                                return;
                            }
                            var pending = api.dialogs().reserve(player);
                            var _ =
                                    jobs.invest(player, node.id())
                                            .thenAccept(
                                                    result -> {
                                                        if (!player.isOnline()) return;
                                                        msg.send(player, result.messageKey());
                                                        if (pending.getAsBoolean()
                                                                && !api.players()
                                                                        .frozen(
                                                                                player
                                                                                        .getUniqueId())) {
                                                            open(player, page);
                                                        }
                                                    });
                        });
    }

    private static ItemStack named(Material material, Component name) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        return stack;
    }
}
