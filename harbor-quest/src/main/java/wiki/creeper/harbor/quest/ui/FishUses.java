package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.economy.api.PriceService;
import wiki.creeper.harbor.economy.content.RecipeDef;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.quest.service.QuestServices;

final class FishUses {
    private FishUses() {}

    static void open(Player p, HarborApi api, QuestServices q) {
        if (!(api.items().read(p.getInventory().getItemInMainHand()).orElse(null)
                instanceof HarborItem.Fish fish)) {
            p.sendMessage(
                    Component.text("이슬 » 알아보고 싶은 물고기를 손에 들고 /사용처 를 눌러 봐요.", NamedTextColor.AQUA));
            return;
        }
        var snap = api.content().snapshot();
        var species = snap.get(FishDef.TYPE, fish.species().id());
        if (species.isEmpty()) return;
        FishDef f = species.get();
        var direct = new ArrayList<Component>();
        var other = new ArrayList<Component>();
        for (var recipe : snap.all(RecipeDef.TYPE).values()) {
            for (var ingredient : recipe.ingredients()) {
                if (!(ingredient instanceof RecipeDef.FishMatch match)) continue;
                var grade = match.gradeMin();
                if (grade != null && !f.grade().isAtLeast(grade)) continue;
                if (match.region() != null && !f.region().equals(match.region())) continue;
                if (!match.fishAny().isEmpty() && !match.fishAny().contains(f.id())) continue;
                var name =
                        snap.get(ItemDef.TYPE, recipe.result().id())
                                .map(ItemDef::name)
                                .orElse(recipe.result().id().name());
                (match.fishAny().isEmpty() ? other : direct)
                        .add(
                                MiniMessage.miniMessage()
                                        .deserialize(name)
                                        .append(Component.text(" · " + match.count() + "마리")));
                break;
            }
        }
        var gifts = new ArrayList<Component>();
        for (var npc : snap.all(NpcDef.TYPE).values()) {
            if (npc.gifts().containsKey(f.id().id()))
                gifts.add(MiniMessage.miniMessage().deserialize(npc.name()));
        }
        var quests = new ArrayList<Component>();
        for (var entry : q.open(api.players().get(p))) {
            var def = entry.getKey();
            if (def.objectives().stream()
                    .anyMatch(
                            o -> o.type().equals("deliver") && f.id().id().equals(o.target().id())))
                quests.add(Component.text(def.name()));
        }
        var menu = new Menu(Component.text("이슬의 물고기 수첩 · " + f.name()), 4);
        menu.band(0).band(3);
        card(menu, p, 10, Material.FURNACE, "지정 재료 · 요리책", direct, "요리");
        card(menu, p, 11, Material.CRAFTING_TABLE, "공통 재료 · 작업대", other, "제작");
        card(menu, p, 13, Material.POPPY, "선호하는 주민", gifts, "도감");
        card(menu, p, 15, Material.PAPER, "진행 중인 지정 납품", quests, "퀘스트");
        List<Component> price = new ArrayList<>();
        api.service(PriceService.class)
                .ifPresent(
                        s -> {
                            var gold = s.quote(p.getUniqueId(), fish);
                            price.add(
                                    Component.text(
                                            gold.isPresent()
                                                    ? "한 마리 예상가 · " + gold.getAsLong() + "G"
                                                    : "판매할 수 없는 어종"));
                        });
        card(menu, p, 16, Material.GOLD_NUGGET, "내 판매 예상가 · 판매 상자", price, "판매");
        menu.button(
                31,
                MenuIcons.of(
                        Material.BOOK,
                        Component.text("재료 안내"),
                        List.of(Component.text("종류와 수량 기준입니다. 해금과 납품 조건은 각 화면에서 확인해요."))),
                null);
        menu.open(p);
    }

    private static void card(
            Menu m,
            Player p,
            int slot,
            Material icon,
            String title,
            List<Component> lines,
            String command) {
        m.button(
                slot,
                MenuIcons.of(
                        icon,
                        Component.text(title, NamedTextColor.YELLOW),
                        lines.isEmpty() ? List.of(Component.text("해당 항목이 없어요.")) : lines),
                lines.isEmpty()
                        ? null
                        : e ->
                                m.afterClick(
                                        p,
                                        () -> {
                                            p.closeInventory();
                                            p.performCommand(command);
                                        }));
    }
}
