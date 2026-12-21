package wiki.creeper.harbor.jobs.ui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.service.JobsManager;

/**
 * Skill tree screen (/스킬, docs 20 2.4). Shows nodes in a chest GUI; clicking a node opens a Dialog
 * to confirm its effect and cost before investing. Custom font node art will switch to icon models
 * once the resource pack is ready (vanilla items for now: invested = enchanted book, available =
 * book, locked = gray dye). Node lore lists rank, effects and what blocks investing, then an empty
 * line and the click hint when the node can be invested in now.
 */
public final class SkillMenu {

    private final HarborApi api;
    private final JobsManager jobs;

    public SkillMenu(HarborApi api, JobsManager jobs) {
        this.api = api;
        this.jobs = jobs;
    }

    private List<Branch> branches(HarborPlayer hp) {
        JobLine line = hp.jobLine().orElse(null);
        List<SkillNode> visible =
                jobs.nodes().values().stream()
                        .filter(
                                n ->
                                        n.kind() == SkillNode.Kind.COMMON
                                                || n.line() == line
                                                || (n.kind() == SkillNode.Kind.LINE_SECOND
                                                        && hp.jobTier().level() >= 3))
                        .sorted(
                                Comparator.comparing(SkillNode::kind)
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
                    for (int offset = 0; offset < width; offset += 7) {
                        branches.add(new Branch(branchName(nodes.getFirst()), levels, offset));
                    }
                });
        return branches;
    }

    void confirmByName(Player player, SkillNode node) {
        List<Branch> branches = branches(api.players().get(player));
        for (int i = 0; i < branches.size(); i++) {
            Branch branch = branches.get(i);
            int index = branch.levels().getOrDefault(node.tier(), List.of()).indexOf(node);
            if (index >= branch.offset() && index < branch.offset() + 7) {
                confirm(player, node, i);
                return;
            }
        }
        api.messages().send(player, InvestResult.JOB_LOCKED.messageKey());
    }

    public void open(Player player, int page) {
        HarborPlayer hp = api.players().get(player);
        MessageService msg = api.messages();
        List<Branch> branches = branches(hp);
        if (branches.isEmpty()) {
            player.sendMessage(Component.text("배울 수 있는 기술이 없습니다."));
            return;
        }
        int current = Math.clamp(page, 0, branches.size() - 1);
        Branch branch = branches.get(current);
        Menu menu =
                new Menu(
                        msg.get(
                                "jobs.skill.title",
                                Placeholder.unparsed(
                                        "mulbineul",
                                        String.valueOf(hp.balance(Currency.MULBINEUL)))),
                        6);
        int start = current / 7 * 7;
        for (int i = start; i < Math.min(branches.size(), start + 7); i++) {
            int target = i;
            Branch b = branches.get(i);
            boolean selected = i == current;
            menu.button(
                    MenuGrid.slot(i - start, branches.size() - start, 0, 1, 7),
                    MenuIcons.of(
                            selected ? Material.NETHER_STAR : Material.AMETHYST_SHARD,
                            Component.text(
                                    b.title(),
                                    selected ? NamedTextColor.GOLD : NamedTextColor.AQUA),
                            List.of(Component.text(selected ? "보고 있는 계열" : "클릭해서 계열 변경"))),
                    selected ? null : e -> menu.afterClick(player, () -> open(player, target)));
        }
        for (int tier = 1; tier <= 3; tier++) {
            List<SkillNode> nodes = branch.levels().getOrDefault(tier, List.of());
            for (int i = 0; i < 7 && branch.offset() + i < nodes.size(); i++) {
                SkillNode node = nodes.get(branch.offset() + i);
                menu.button(
                        MenuGrid.slot(i, nodes.size() - branch.offset(), tier, 1, 7),
                        icon(hp, node),
                        e -> menu.afterClick(player, () -> confirm(player, node, current)));
            }
        }
        if (current > 0)
            menu.button(
                    46,
                    named(Material.ARROW, msg.get("jobs.skill.previous")),
                    e -> menu.afterClick(player, () -> open(player, current - 1)));
        if (current + 1 < branches.size())
            menu.button(
                    52,
                    named(Material.ARROW, msg.get("jobs.skill.next")),
                    e -> menu.afterClick(player, () -> open(player, current + 1)));
        menu.button(
                49,
                MenuIcons.of(
                        Material.WRITABLE_BOOK,
                        Component.text(
                                branch.title() + "  " + (current + 1) + "/" + branches.size(),
                                NamedTextColor.GOLD),
                        List.of(
                                Component.text("위에서 아래로 1단 · 2단 · 3단"),
                                Component.text("클릭하면 직업 정보를 열어요"))),
                e -> menu.afterClick(player, () -> player.performCommand("직업")));
        menu.open(player);
    }

    private record Branch(
            String title, java.util.Map<Integer, List<SkillNode>> levels, int offset) {}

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

    private ItemStack icon(HarborPlayer hp, SkillNode node) {
        JobsData data = jobs.data(hp);
        int rank = data.rank(node.id());
        InvestResult check = jobs.checkInvest(hp, node.id());
        Material material =
                rank > 0
                        ? Material.ENCHANTED_BOOK
                        : check == InvestResult.OK || check == InvestResult.NOT_ENOUGH_MULBINEUL
                                ? Material.BOOK
                                : Material.GRAY_DYE;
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
        if (node.isActive()) {
            lore.add(
                    msg.get(
                            "jobs.skill.lore.active",
                            Placeholder.unparsed("minutes", String.valueOf(node.cooldown() / 60))));
        }
        if (check != InvestResult.OK && rank < node.maxRank()) {
            lore.add(msg.get(check.messageKey()));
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

    private void confirm(Player player, SkillNode node, int page) {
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
        player.closeInventory();
        api.dialogs()
                .confirm(
                        player,
                        Component.text(node.name()),
                        List.of(
                                msg.get(
                                        "jobs.skill.confirm",
                                        Placeholder.unparsed("cost", String.valueOf(node.cost())))),
                        msg.get("jobs.skill.yes"),
                        msg.get("jobs.skill.no"),
                        ok -> {
                            if (!ok) {
                                open(player, page);
                                return;
                            }
                            if (!player.isOnline()) return;
                            if (!node.equals(jobs.nodes().get(node.id()))) {
                                msg.send(player, "jobs.invest.changed");
                                open(player, page);
                                return;
                            }
                            var _ =
                                    jobs.invest(player, node.id())
                                            .thenAccept(
                                                    result -> {
                                                        msg.send(player, result.messageKey());
                                                        if (player.isOnline()) {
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
