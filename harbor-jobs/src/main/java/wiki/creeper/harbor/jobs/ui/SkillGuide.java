package wiki.creeper.harbor.jobs.ui;

import static wiki.creeper.harbor.jobs.ui.JobDialog.value;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.service.JobsManager;

/** Bind choices to skill IDs. A partial search can open a detail, never a purchase. */
record SkillGuide(HarborApi api, JobsManager jobs, SkillMenu tree) {
    private static final int PER_PAGE = 8;

    void learned(Player player) {
        list(player, true, "", 0);
    }

    void prompt(Player player, boolean invest, String initial, Runnable back) {
        var screen = new JobDialog(api, player);
        screen.menu().guide(GuideTopic.SKILLS);
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        screen.text(invest ? "invest" : "search"),
                        List.of(screen.text(invest ? "exact" : "query")),
                        screen.text("skill_name"),
                        initial,
                        48,
                        false,
                        screen.text("search"),
                        screen.text("back"),
                        input -> {
                            if (!player.isOnline() || api.players().frozen(player.getUniqueId()))
                                return;
                            if (input.isBlank()
                                    || input.length() > 48
                                    || input.chars().anyMatch(Character::isISOControl)) {
                                prompt(player, invest, "", back);
                                return;
                            }
                            search(player, input, invest);
                        },
                        back);
    }

    static Optional<SkillNode> single(List<SkillNode> matches, String query, boolean invest) {
        if (query.isBlank()) return Optional.empty();
        var exact = JobPlayerCommands.exact(matches, query);
        if (exact.size() == 1) return Optional.of(exact.getFirst());
        if (!invest && matches.size() == 1) return Optional.of(matches.getFirst());
        return Optional.empty();
    }

    void search(Player player, String query, boolean invest) {
        var matches = JobPlayerCommands.matches(jobs.nodes().values(), query);
        if (query.isBlank() || matches.isEmpty()) {
            var screen = new JobDialog(api, player);
            screen.menu().guide(GuideTopic.SKILLS);
            screen.menu()
                    .add(
                            screen.text("search_again"),
                            () -> prompt(player, invest, "", () -> tree.open(player, 0)));
            screen.command("tree", "스킬");
            screen.show("search", List.of(api.messages().get("jobs.invest.unknown_node")));
            return;
        }
        var selected = single(matches, query, invest);
        if (selected.isEmpty()) {
            list(player, false, query, 0);
            return;
        }
        var node = selected.get();
        if (invest) tree.confirmByName(player, node);
        else detail(player, node, () -> list(player, false, query, 0));
    }

    static List<SkillNode> page(List<SkillNode> nodes, int index) {
        int from = Math.clamp(index, 0, Math.max(0, (nodes.size() - 1) / PER_PAGE)) * PER_PAGE;
        return nodes.subList(from, Math.min(from + PER_PAGE, nodes.size()));
    }

    private void list(Player player, boolean learned, String query, int index) {
        var data = jobs.data(api.players().get(player));
        List<SkillNode> nodes =
                learned
                        ? jobs.nodes().values().stream()
                                .filter(n -> data.rank(n.id()) > 0)
                                .sorted(
                                        Comparator.comparing(SkillNode::tree)
                                                .thenComparing(SkillNode::name))
                                .toList()
                        : JobPlayerCommands.matches(jobs.nodes().values(), query);
        int pages = Math.max(1, Math.ceilDiv(nodes.size(), PER_PAGE));
        int current = Math.clamp(index, 0, pages - 1);
        var screen = new JobDialog(api, player);
        screen.menu().guide(GuideTopic.SKILLS);
        Runnable back = () -> list(player, learned, query, current);
        for (var node : page(nodes, current)) {
            screen.menu()
                    .add(
                            screen.text(
                                    "skill",
                                    value("name", node.name()),
                                    value("rank", data.rank(node.id())),
                                    value("max", node.maxRank())),
                            summary(player, node),
                            () -> detail(player, node, back));
        }
        if (current > 0)
            screen.menu()
                    .add(screen.text("previous"), () -> list(player, learned, query, current - 1));
        if (current + 1 < pages)
            screen.menu().add(screen.text("next"), () -> list(player, learned, query, current + 1));
        screen.menu().add(screen.text("search"), () -> prompt(player, false, "", back));
        if (!learned) screen.command("learned", "스킬 보유");
        screen.command("tree", "스킬");
        screen.home();
        var body = new ArrayList<Component>();
        if (nodes.isEmpty())
            body.add(
                    api.messages()
                            .get(learned ? "jobs.commands.empty" : "jobs.invest.unknown_node"));
        else
            body.add(
                    screen.text(
                            "page",
                            value("count", nodes.size()),
                            value("page", current + 1),
                            value("pages", pages)));
        if (!learned) body.add(screen.text("matches", value("query", query)));
        screen.show(learned ? "learned" : "search", body);
    }

    private Component summary(Player player, SkillNode node) {
        var data = jobs.data(api.players().get(player));
        return api.messages()
                .get(
                        "jobs.commands.skill",
                        value("name", node.name()),
                        value("tree", tree.branchName(node)),
                        value("rank", data.rank(node.id())),
                        value("max", node.maxRank()),
                        value("cost", node.cost()));
    }

    private void detail(Player player, SkillNode node, Runnable back) {
        var screen = new JobDialog(api, player);
        screen.menu().guide(GuideTopic.SKILLS);
        var hp = api.players().get(player);
        var msg = api.messages();
        if (!node.equals(jobs.nodes().get(node.id()))) {
            screen.menu().add(screen.text("back"), back);
            screen.command("tree", "스킬");
            screen.show("search", List.of(msg.get("jobs.invest.changed")));
            return;
        }
        var body = new ArrayList<Component>();
        body.add(summary(player, node));
        body.add(
                msg.get(SkillMenu.tip(node))
                        .color(net.kyori.adventure.text.format.NamedTextColor.WHITE));
        body.addAll(effectsOf(node));
        if (node.isActive())
            body.add(msg.get("jobs.skill.lore.active", value("minutes", node.cooldown() / 60)));
        var check = jobs.checkInvest(hp, node.id());
        if (check == InvestResult.OK) {
            screen.menu()
                    .add(
                            screen.text("quote", value("cost", node.cost())),
                            () ->
                                    tree.confirmByName(
                                            player, node, () -> detail(player, node, back)));
        } else {
            body.add(Component.empty());
            body.add(tree.gate(hp, node).orElseGet(() -> msg.get(check.messageKey())));
        }
        screen.menu().add(screen.text("back"), back);
        screen.menu()
                .add(
                        screen.text("search"),
                        () -> prompt(player, false, "", () -> detail(player, node, back)));
        screen.command("tree", "스킬");
        screen.home();
        screen.menu().show(screen.text("detail", value("name", node.name())), body, 2);
    }

    /** Free comparison for the journey objective. No investment action is exposed here. */
    void compare(Player player) {
        var casting = jobs.nodes().get(SkillId.parse("skill/common/casting"));
        var feel = jobs.nodes().get(SkillId.parse("skill/common/feel"));
        if (casting == null || feel == null) {
            api.messages().send(player, "jobs.invest.unknown_node");
            return;
        }
        var screen = new JobDialog(api, player);
        screen.menu().guide(GuideTopic.SKILLS);
        var body = new ArrayList<Component>();
        body.add(api.messages().get("jobs.commands.comparison"));
        for (var node : List.of(casting, feel)) {
            body.add(Component.empty());
            body.add(summary(player, node));
            body.add(
                    api.messages()
                            .get(SkillMenu.tip(node))
                            .color(net.kyori.adventure.text.format.NamedTextColor.WHITE));
            body.addAll(effectsOf(node));
        }
        screen.home();
        screen.command("techniques", "기술");
        screen.show("compare", body);
        var id = player.getUniqueId();
        if (!api.flags().hasPlayer(id, "journey/skills")) {
            var _ = api.flags().setPlayer(id, FlagService.Scope.SEASON, "journey/skills");
        }
    }

    private List<Component> effectsOf(SkillNode node) {
        return node.effects().stream()
                .map(
                        effect -> {
                            var text = SkillEffectText.of(effect, node.name());
                            return api.messages()
                                    .get(
                                            "jobs.skill.lore.effect",
                                            Placeholder.unparsed("stat", text.label()),
                                            Placeholder.unparsed("value", text.value()));
                        })
                .toList();
    }
}
