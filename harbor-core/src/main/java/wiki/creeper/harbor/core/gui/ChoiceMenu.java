package wiki.creeper.harbor.core.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;

/** Paper single-selection lists. The selected index always belongs to the original list. */
public final class ChoiceMenu extends Menu {
    private static final int PAGE = ChoicePage.CAPACITY;

    public enum Theme {
        FISH(Material.COD, Material.COD),
        HISTORY(Material.WRITABLE_BOOK, Material.BOOK),
        AVAILABLE(Material.COMPASS, Material.MAP),
        COMPLETED(Material.NETHER_STAR, Material.WRITTEN_BOOK),
        DETAIL(Material.WRITABLE_BOOK, Material.COMPASS, Material.CHEST, Material.BARRIER),
        PREVIEW(Material.SPYGLASS, Material.ARROW),
        ARCHIVE(Material.CLOCK, Material.ARROW),
        REQUESTS(Material.OAK_SIGN, Material.PAPER),
        OFFER(Material.FEATHER, Material.LIME_DYE, Material.RED_DYE),
        DAILY(Material.SUNFLOWER, Material.PAPER),
        WEEKLY(Material.CLOCK, Material.WRITABLE_BOOK),
        COLLECT(Material.TROPICAL_FISH_BUCKET, Material.NAUTILUS_SHELL),
        AFFINITY(Material.POPPY, Material.PINK_TULIP),
        SCORES(Material.GOLD_INGOT, Material.PAPER),
        JOURNAL(Material.WRITABLE_BOOK, Material.PAPER),
        BOARD(Material.CLOCK, Material.CLOCK, Material.WRITABLE_BOOK),
        NPC(Material.BOOK, Material.FEATHER),
        AIRSHIP(Material.COMPASS, Material.MAP),
        HOUSE(Material.OAK_SIGN, Material.OAK_DOOR, Material.PLAYER_HEAD, Material.IRON_DOOR),
        FRIEND(
                Material.PLAYER_HEAD,
                Material.WRITABLE_BOOK,
                Material.PLAYER_HEAD,
                Material.NETHER_STAR,
                Material.BARRIER),
        PRAISE(
                Material.POPPY,
                Material.PINK_TULIP,
                Material.FISHING_ROD,
                Material.CAKE,
                Material.LEATHER_CHESTPLATE,
                Material.PUFFERFISH),
        ROD(Material.FISHING_ROD, Material.ENCHANTED_BOOK),
        JOB(Material.EXPERIENCE_BOTTLE, Material.NETHER_STAR),
        PET(Material.LEAD, Material.NAME_TAG, Material.BONE, Material.HEART_OF_THE_SEA),
        MAHJONG(
                Material.BAMBOO,
                Material.LIME_DYE,
                Material.YELLOW_DYE,
                Material.RED_DYE,
                Material.OAK_SIGN,
                Material.OAK_DOOR,
                Material.GOLD_INGOT,
                Material.BOOK,
                Material.NETHER_STAR);

        private final Material header;
        private final com.google.common.collect.ImmutableList<Material> entries;

        Theme(Material header, Material... entries) {
            this.header = header;
            this.entries = com.google.common.collect.ImmutableList.copyOf(entries);
        }

        private Material icon(int i, int size, boolean hint) {
            if (this == DETAIL && hint) return Material.BARRIER;
            if (this == ROD && i == size - 1) return Material.BARRIER;
            if ((this == DETAIL || this == AVAILABLE || this == COMPLETED) && i == size - 1)
                return Material.ARROW;
            if (this == JOURNAL && i >= size - 2)
                return i == size - 1 ? Material.WRITTEN_BOOK : Material.COMPASS;
            if (this == SCORES && i < 3)
                return switch (i) {
                    case 0 -> Material.GOLD_INGOT;
                    case 1 -> Material.IRON_INGOT;
                    default -> Material.COPPER_INGOT;
                };
            return entries.get(Math.min(entries.size() - 1, i));
        }
    }

    private ChoiceMenu(Component title, int rows) {
        super(title, rows);
        oneShot();
    }

    public static Menu fishDetail(Component title) {
        return new ChoiceMenu(title, 6).design(InventoryPage.FISH);
    }

    public static void show(
            HarborApi api,
            Theme theme,
            Player player,
            Component title,
            List<Component> body,
            List<Dialogs.Choice> options,
            IntConsumer select) {
        show(api, theme, player, title, body, options, select, "", 0);
    }

    public static void show(
            HarborApi api,
            Theme theme,
            Player player,
            Component title,
            List<Component> body,
            List<Dialogs.Choice> options,
            IntConsumer select,
            String objective,
            double progress) {
        var screen =
                new Screen(
                        api,
                        theme,
                        player,
                        title,
                        List.copyOf(body),
                        List.copyOf(options),
                        select,
                        objective,
                        progress);
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu current) {
            current.afterClick(player, () -> screen.open(0));
        } else screen.open(0);
    }

    public static void records(
            HarborApi api, Theme theme, Player p, Component title, List<Component> lines) {
        var items =
                lines.stream().map(line -> new Dialogs.Choice(line, Component.empty())).toList();
        new Screen(api, theme, p, title, List.of(), items, null, "", 0).open(0);
    }

    private record Screen(
            HarborApi api,
            Theme theme,
            Player player,
            Component title,
            List<Component> body,
            List<Dialogs.Choice> options,
            @Nullable IntConsumer select,
            String objective,
            double progress) {
        void open(int page) {
            if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return;
            var layout = new ChoicePage(options.size(), page);
            int start = layout.start();
            int count = layout.count();
            int rows = layout.rows();
            var action = select;
            var menu = new ChoiceMenu(title, rows);
            boolean illustratedChoices = false;
            switch (theme) {
                case ROD -> menu.design(InventoryPage.ENCHANT);
                case DETAIL -> {
                    menu.design(InventoryPage.DETAIL);
                    menu.caption(1, objective);
                    menu.caption(2, Long.toString(Math.round(116 * Math.clamp(progress, 0, 1))));
                }
                case DAILY -> menu.design(InventoryPage.DAILY);
                case WEEKLY -> menu.design(InventoryPage.WEEKLY);
                case COLLECT -> menu.design(InventoryPage.COLLECT);
                case PET -> menu.design(InventoryPage.PET);
                case AIRSHIP -> menu.design(InventoryPage.AIRSHIP);
                default -> {
                    menu.design(InventoryPage.CATALOG);
                    switch (theme) {
                        case BOARD -> menu.guide(GuideTopic.REQUESTS);
                        case FRIEND -> menu.guide(GuideTopic.FRIENDS);
                        case MAHJONG -> menu.guide(GuideTopic.MAHJONG);
                        default -> {}
                    }
                    menu.caption(99, theme.name());
                    illustratedChoices = count <= 4 && theme != Theme.SCORES;
                }
            }
            menu.caption(0, (page + 1) + " / " + Math.max(1, Math.ceilDiv(options.size(), PAGE)));
            for (int i = 0; i < body.size(); i++)
                menu.caption(100 + i, PanelCanvas.plain(body.get(i)));
            var msg = api.messages();
            menu.button(13, MenuIcons.of(theme.header, title, body), null);
            for (int j = 0; j < count; j++) {
                int i = start + j;
                var choice = options.get(i);
                var lore = new ArrayList<Component>();
                if (!choice.tooltip().equals(Component.empty())) lore.add(choice.tooltip());
                if (!body.isEmpty()) {
                    if (!lore.isEmpty()) lore.add(Component.empty());
                    if (body.size() <= 3) lore.addAll(body);
                    else lore.add(msg.get("browse.details"));
                }
                int slot = layout.slot(j, theme.name());
                if (illustratedChoices && slot != 49) slot = 18 + slot % 9;
                menu.button(
                        slot,
                        MenuIcons.of(
                                theme.icon(
                                        i,
                                        options.size(),
                                        !choice.tooltip().equals(Component.empty())),
                                choice.label(),
                                lore),
                        action == null
                                ? null
                                : e -> {
                                    if (e.getClick() != ClickType.LEFT
                                            && e.getClick() != ClickType.RIGHT) return;
                                    menu.afterClick(
                                            player,
                                            () -> {
                                                if (api.players().frozen(player.getUniqueId()))
                                                    return;
                                                player.closeInventory();
                                                action.accept(i);
                                            });
                                });
            }
            int bottom = (rows - 1) * 9;
            if (page > 0)
                menu.button(
                        bottom + 1,
                        MenuIcons.of(Material.ARROW, msg.get("browse.previous"), List.of()),
                        e -> menu.afterClick(player, () -> open(page - 1)));
            if (start + count < options.size())
                menu.button(
                        bottom + 7,
                        MenuIcons.of(Material.ARROW, msg.get("browse.next"), List.of()),
                        e -> menu.afterClick(player, () -> open(page + 1)));
            if (options.size() > PAGE)
                menu.button(
                        bottom + 4,
                        MenuIcons.of(
                                Material.PAPER,
                                msg.get(
                                        "browse.page",
                                        Placeholder.unparsed("now", String.valueOf(page + 1)),
                                        Placeholder.unparsed(
                                                "total",
                                                String.valueOf(
                                                        Math.ceilDiv(options.size(), PAGE)))),
                                List.of()),
                        null);
            menu.open(player);
        }
    }
}
