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
import wiki.creeper.harbor.npc.api.ResidentJournal;
import wiki.creeper.harbor.quest.service.QuestServices;

final class FishUses {
    private FishUses() {}

    static void open(Player p, HarborApi api, QuestServices q) {
        var held = p.getInventory().getItemInMainHand();
        var item = api.items().read(held);
        if (!(item.orElse(null) instanceof HarborItem.Fish fish)) {
            if (!held.isEmpty()
                    && (held.getType() != Material.POTION
                            || (held.getItemMeta()
                                            instanceof org.bukkit.inventory.meta.PotionMeta potion
                                    && potion.getBasePotionType()
                                            == org.bukkit.potion.PotionType.WATER
                                    && !potion.hasCustomEffects()))) {
                if (ingredientMenu(p, api, item, held.getType().getKey().asString())) return;
            }
            api.messages().send(p, "inn_book.uses");
            return;
        }
        var snap = api.content().snapshot();
        var species = snap.get(FishDef.TYPE, fish.species().id());
        if (species.isEmpty()) return;
        FishDef f = species.get();
        var direct = new ArrayList<Component>();
        var other = new ArrayList<Component>();
        for (var recipe : snap.all(RecipeDef.TYPE).values()) {
            if (hidden(recipe, api, p)) continue;
            for (var ingredient : recipe.ingredients()) {
                if (!(ingredient instanceof RecipeDef.FishMatch match)) continue;
                var grade = match.gradeMin();
                if (grade != null && !f.grade().isAtLeast(grade)) continue;
                if (match.region() != null && !f.region().equals(match.region())) continue;
                if (!match.fishAny().isEmpty() && !match.fishAny().contains(f.id())) continue;
                var name =
                        snap.get(ItemDef.TYPE, recipe.result().id())
                                .map(ItemDef::name)
                                .filter(n -> !n.isBlank())
                                .orElse(null);
                if (name == null) continue;
                (match.fishAny().isEmpty() ? other : direct)
                        .add(
                                MiniMessage.miniMessage()
                                        .deserialize(name)
                                        .append(Component.text(" · " + match.count() + "마리")));
                break;
            }
        }
        var gifts =
                api.service(ResidentJournal.class)
                        .map(journal -> journal.reactions(p, f.id().id()))
                        .orElse(List.of());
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
        menu.button(
                13,
                MenuIcons.of(
                        Material.POPPY,
                        api.messages().get("resident.gift.reactions"),
                        gifts.isEmpty() ? List.of(api.messages().get("resident.discover")) : gifts),
                click ->
                        menu.afterClick(
                                p,
                                () -> {
                                    p.closeInventory();
                                    p.performCommand("주민");
                                }));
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

    private static boolean hidden(RecipeDef recipe, HarborApi api, Player p) {
        return recipe.unlock().flags().contains("gather/clam_soup")
                && !api.flags().hasPlayer(p.getUniqueId(), "gather/clam_soup");
    }

    private static boolean ingredientMenu(
            Player p, HarborApi api, java.util.Optional<HarborItem> held, String key) {
        var snap = api.content().snapshot();
        var lines = new ArrayList<Component>();
        for (var recipe : snap.all(RecipeDef.TYPE).values()) {
            if (recipe.station() != RecipeDef.Station.COOKING || hidden(recipe, api, p)) continue;
            for (var ingredient : recipe.ingredients()) {
                boolean match =
                        switch (ingredient) {
                            case RecipeDef.Item item ->
                                    held.orElse(null) instanceof HarborItem.Plain plain
                                            && item.item().equals(plain.id());
                            case RecipeDef.Vanilla van -> held.isEmpty() && van.key().equals(key);
                            case RecipeDef.FishMatch ignored -> false;
                        };
                if (!match) continue;
                snap.get(ItemDef.TYPE, recipe.result().id())
                        .ifPresent(
                                def ->
                                        lines.add(
                                                MiniMessage.miniMessage()
                                                        .deserialize(def.name())
                                                        .append(
                                                                Component.text(
                                                                        " × "
                                                                                + ingredient
                                                                                        .count()))));
            }
        }
        boolean hasRecipes = !lines.isEmpty();
        if (held.orElse(null) instanceof HarborItem.Plain plain) {
            var known =
                    api.service(ResidentJournal.class)
                            .map(j -> j.reactions(p, plain.id().id()))
                            .orElse(List.of());
            if (!known.isEmpty()) {
                if (hasRecipes) {
                    lines.add(Component.empty());
                    lines.add(api.messages().get("resident.gift.reactions"));
                }
                lines.addAll(known);
            }
        }
        if (lines.isEmpty()) return false;
        String material =
                held.orElse(null) instanceof HarborItem.Plain plain
                        ? plain.id().id().name()
                        : p.getInventory().getItemInMainHand().getType().getKey().value();
        String source = "gather.source." + material;
        if (api.messages().has(source)) lines.add(api.messages().get(source));
        var name = api.messages().get(hasRecipes ? "inn_book.recipes" : "resident.gift.reactions");
        var menu = new Menu(name, 3);
        menu.band(0).band(2);
        menu.button(
                13,
                MenuIcons.of(p.getInventory().getItemInMainHand(), name, lines),
                ev ->
                        menu.afterClick(
                                p,
                                () -> {
                                    p.closeInventory();
                                    p.performCommand(hasRecipes ? "요리" : "주민");
                                }));
        menu.open(p);
        return true;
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
