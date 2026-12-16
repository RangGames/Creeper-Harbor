package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.npc.content.CutsceneDef;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.quest.content.LifeObjective;
import wiki.creeper.harbor.quest.content.QuestDef;

/**
 * Editor pickers (chest GUI, paged). Shows fish, items, NPCs, regions, quests, cutscenes and grades
 * from the content snapshot as icons and returns the chosen value (ID text).
 */
final class EditorPickers {

    /** One choice. value is the text written to the YAML. */
    record Option(ItemStack icon, String value) {}

    private static final int PER_PAGE = 45;

    private final HarborApi api;

    EditorPickers(HarborApi api) {
        this.api = api;
    }

    private MessageService msg() {
        return api.messages();
    }

    private ContentSnapshot snapshot() {
        return api.content().snapshot();
    }

    void pick(
            Player player,
            Component title,
            List<Option> options,
            Consumer<String> onPick,
            Runnable back) {
        show(player, title, options, onPick, back, 0);
    }

    private void show(
            Player player,
            Component title,
            List<Option> options,
            Consumer<String> onPick,
            Runnable back,
            int page) {
        int pages = Math.max(1, (options.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu = new Menu(title, 6);
        int start = shown * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < options.size(); i++) {
            Option o = options.get(start + i);
            menu.button(i, o.icon(), e -> onPick.accept(o.value()));
        }
        for (int i = 45; i < 54; i++) {
            menu.button(i, MenuIcons.filler(), null);
        }
        menu.button(
                45,
                MenuIcons.icon(Material.ARROW, msg().get("quest.dialog.back")),
                e -> back.run());
        if (shown > 0) {
            menu.button(
                    48,
                    MenuIcons.icon(Material.ARROW, msg().get("quest.menu.previous")),
                    e -> show(player, title, options, onPick, back, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    50,
                    MenuIcons.icon(Material.ARROW, msg().get("quest.menu.next")),
                    e -> show(player, title, options, onPick, back, shown + 1));
        }
        menu.open(player);
    }

    // ------------------------------------------------------------------ Lists

    private Option option(Material material, String label, String value) {
        return new Option(
                MenuIcons.icon(
                        material,
                        msg().get("quest.editor.pick.label", Placeholder.unparsed("label", label)),
                        List.of(
                                msg().get(
                                                "quest.editor.pick.value",
                                                Placeholder.unparsed("value", value))),
                        false),
                value);
    }

    List<Option> fish() {
        String baseItem =
                snapshot()
                        .single(Balance.TYPE)
                        .string("items.fish_base_item")
                        .orElse("minecraft:cod");
        Material base = Optional.ofNullable(Material.matchMaterial(baseItem)).orElse(Material.COD);
        List<Option> out = new ArrayList<>();
        snapshot().all(FishDef.TYPE).values().stream()
                .sorted(Comparator.comparingInt(FishDef::no))
                .forEach(
                        f -> {
                            Option o =
                                    option(
                                            base,
                                            "No."
                                                    + f.no()
                                                    + " "
                                                    + f.name()
                                                    + " · "
                                                    + f.grade().key(),
                                            f.id().id().toString());
                            ItemModels.apply(o.icon(), f.model());
                            out.add(o);
                        });
        return out;
    }

    /** Any fish · grade or higher · exact grade. */
    List<Option> catchTargets() {
        List<Option> out = new ArrayList<>();
        out.add(option(Material.BUCKET, plain("quest.target.any"), "any"));
        for (Grade g : Grade.values()) {
            String name = plain("quest.grade." + g.key());
            out.add(option(Material.GOLD_NUGGET, name + "+", "grade:" + g.key() + "+"));
            out.add(option(Material.IRON_NUGGET, name, "grade:" + g.key()));
        }
        return out;
    }

    List<Option> lifeTargets(String type) {
        List<Option> out = new ArrayList<>();
        out.add(option(Material.BOOK, plain("quest.target.any_" + type), "any"));
        if (type.equals("gather")) {
            for (String key : LifeObjective.VANILLA_GATHER.stream().sorted().toList()) {
                out.add(
                        option(
                                Optional.ofNullable(Material.matchMaterial(key))
                                        .orElse(Material.PAPER),
                                plain("gather.loot." + key.substring("minecraft:".length())),
                                key));
            }
        }
        var valid = LifeObjective.available(snapshot(), type);
        out.addAll(items(d -> valid.test(d.id().id())));
        return out;
    }

    List<Option> items() {
        return items(d -> true);
    }

    private List<Option> items(java.util.function.Predicate<ItemDef> include) {
        List<Option> out = new ArrayList<>();
        snapshot().all(ItemDef.TYPE).values().stream()
                .filter(include)
                .sorted(Comparator.comparing(d -> d.id().id().toString()))
                .forEach(
                        d -> {
                            Material m =
                                    Optional.ofNullable(Material.matchMaterial(d.baseItem()))
                                            .orElse(Material.PAPER);
                            Option o = option(m, d.name(), d.id().id().toString());
                            ItemModels.apply(o.icon(), d.model());
                            out.add(o);
                        });
        return out;
    }

    List<Option> npcs() {
        List<Option> out = new ArrayList<>();
        if (!snapshot().typeNames().contains(NpcDef.TYPE.name())) {
            return out;
        }
        snapshot().all(NpcDef.TYPE).values().stream()
                .sorted(Comparator.comparing(d -> d.id().id().toString()))
                .forEach(
                        d ->
                                out.add(
                                        option(
                                                Material.VILLAGER_SPAWN_EGG,
                                                d.name(),
                                                d.id().id().toString())));
        return out;
    }

    List<Option> regions(String prefix) {
        List<Option> out = new ArrayList<>();
        snapshot().all(RegionDef.TYPE).values().stream()
                .sorted(Comparator.comparing(d -> d.id().id().toString()))
                .forEach(d -> out.add(option(Material.FILLED_MAP, d.name(), prefix + d.id().id())));
        return out;
    }

    List<Option> quests(String except) {
        List<Option> out = new ArrayList<>();
        snapshot().all(QuestDef.TYPE).values().stream()
                .filter(d -> !d.id().id().toString().equals(except))
                .sorted(Comparator.comparing(d -> d.id().id().toString()))
                .forEach(d -> out.add(option(Material.BOOK, d.name(), d.id().id().toString())));
        return out;
    }

    List<Option> cutscenes() {
        List<Option> out = new ArrayList<>();
        if (!snapshot().typeNames().contains(CutsceneDef.TYPE.name())) {
            return out;
        }
        snapshot().all(CutsceneDef.TYPE).values().stream()
                .sorted(Comparator.comparing(d -> d.id().toString()))
                .forEach(
                        d -> out.add(option(Material.ENDER_EYE, d.id().name(), d.id().toString())));
        return out;
    }

    private String plain(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(msg().get(key));
    }
}
