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
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;

/** Illustrated, single-selection lists. The selected index always belongs to the original list. */
public final class ChoiceMenu extends Menu {
    private static final int PAGE = ChoicePage.CAPACITY;
    private final Theme theme;

    public enum Theme {
        AFFINITY("GiftMenu#open", Material.POPPY, Material.PINK_TULIP),
        SCORES("RankingMenu#open", Material.GOLD_INGOT, Material.PAPER),
        JOURNAL("QuestBook#open", Material.WRITABLE_BOOK, Material.PAPER),
        BOARD("QuestBook#open", Material.CLOCK, Material.CLOCK, Material.WRITABLE_BOOK),
        NPC("HarborGuide#open", Material.BOOK, Material.FEATHER),
        AIRSHIP("WorldCommands#openChart", Material.COMPASS, Material.MAP),
        HOUSE(
                "HousingMenu#flagsMenu",
                Material.OAK_SIGN,
                Material.OAK_DOOR,
                Material.PLAYER_HEAD,
                Material.IRON_DOOR),
        FRIEND(
                "FriendMenu#show",
                Material.PLAYER_HEAD,
                Material.WRITABLE_BOOK,
                Material.PLAYER_HEAD,
                Material.NETHER_STAR,
                Material.BARRIER),
        PRAISE(
                "GiftMenu#open",
                Material.POPPY,
                Material.PINK_TULIP,
                Material.FISHING_ROD,
                Material.CAKE,
                Material.LEATHER_CHESTPLATE,
                Material.PUFFERFISH),
        ROD("RodMenu#open", Material.FISHING_ROD, Material.ENCHANTED_BOOK),
        JOB("SkillMenu#open", Material.EXPERIENCE_BOTTLE, Material.NETHER_STAR),
        PET(
                "ShopMenus#openWardrobeHub",
                Material.LEAD,
                Material.NAME_TAG,
                Material.BONE,
                Material.HEART_OF_THE_SEA),
        MAHJONG(
                "HousingMenu#showHub",
                Material.BAMBOO,
                Material.LIME_DYE,
                Material.YELLOW_DYE,
                Material.RED_DYE,
                Material.OAK_SIGN,
                Material.OAK_DOOR,
                Material.GOLD_INGOT,
                Material.BOOK,
                Material.NETHER_STAR);

        private final String artwork;
        private final Material header;
        private final com.google.common.collect.ImmutableList<Material> entries;

        Theme(String artwork, Material header, Material... entries) {
            this.artwork = artwork;
            this.header = header;
            this.entries = com.google.common.collect.ImmutableList.copyOf(entries);
        }

        private Material icon(int i, int size) {
            if (this == ROD && i == size - 1) return Material.BARRIER;
            return entries.get(Math.min(entries.size() - 1, i));
        }
    }

    private ChoiceMenu(Component title, int rows, Theme theme) {
        super(title, rows);
        this.theme = theme;
        oneShot();
    }

    @Override
    String artworkKey() {
        return theme.artwork;
    }

    public static void show(
            HarborApi api,
            Theme theme,
            Player player,
            Component title,
            List<Component> body,
            List<Dialogs.Choice> options,
            IntConsumer select) {
        var screen =
                new Screen(
                        api, theme, player, title, List.copyOf(body), List.copyOf(options), select);
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu current) {
            current.afterClick(player, () -> screen.open(0));
        } else screen.open(0);
    }

    public static void records(
            HarborApi api, Theme theme, Player p, Component title, List<Component> lines) {
        var items =
                lines.stream().map(line -> new Dialogs.Choice(line, Component.empty())).toList();
        new Screen(api, theme, p, title, List.of(), items, null).open(0);
    }

    private record Screen(
            HarborApi api,
            Theme theme,
            Player player,
            Component title,
            List<Component> body,
            List<Dialogs.Choice> options,
            @Nullable IntConsumer select) {
        void open(int page) {
            if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return;
            var layout = new ChoicePage(options.size(), page);
            int start = layout.start();
            int count = layout.count();
            int rows = layout.rows();
            var action = select;
            var menu = new ChoiceMenu(title, rows, theme);
            var msg = api.messages();
            menu.button(4, MenuIcons.of(theme.header, title, body), null);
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
                int slot = layout.slot(j);
                menu.button(
                        slot,
                        MenuIcons.of(theme.icon(i, options.size()), choice.label(), lore),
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
