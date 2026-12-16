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
        FISH(0, Material.COD, Material.COD),
        HISTORY(1, Material.WRITABLE_BOOK, Material.BOOK),
        AVAILABLE(2, Material.COMPASS, Material.MAP),
        COMPLETED(3, Material.NETHER_STAR, Material.WRITTEN_BOOK),
        DETAIL(4, Material.WRITABLE_BOOK, Material.COMPASS, Material.CHEST, Material.BARRIER),
        PREVIEW(5, Material.SPYGLASS, Material.ARROW),
        ARCHIVE(6, Material.CLOCK, Material.ARROW),
        REQUESTS(7, Material.OAK_SIGN, Material.PAPER),
        OFFER(8, Material.FEATHER, Material.LIME_DYE, Material.RED_DYE),
        DAILY(9, Material.SUNFLOWER, Material.PAPER),
        WEEKLY(10, Material.CLOCK, Material.WRITABLE_BOOK),
        COLLECT(11, Material.TROPICAL_FISH_BUCKET, Material.NAUTILUS_SHELL),
        AFFINITY(12, Material.POPPY, Material.PINK_TULIP),
        SCORES(13, Material.GOLD_INGOT, Material.PAPER),
        JOURNAL(14, Material.WRITABLE_BOOK, Material.PAPER),
        BOARD(15, Material.CLOCK, Material.CLOCK, Material.WRITABLE_BOOK),
        NPC(16, Material.BOOK, Material.FEATHER),
        AIRSHIP(17, Material.COMPASS, Material.MAP),
        HOUSE(18, Material.OAK_SIGN, Material.OAK_DOOR, Material.PLAYER_HEAD, Material.IRON_DOOR),
        FRIEND(
                19,
                Material.PLAYER_HEAD,
                Material.WRITABLE_BOOK,
                Material.PLAYER_HEAD,
                Material.NETHER_STAR,
                Material.BARRIER),
        PRAISE(
                20,
                Material.POPPY,
                Material.PINK_TULIP,
                Material.FISHING_ROD,
                Material.CAKE,
                Material.LEATHER_CHESTPLATE,
                Material.PUFFERFISH),
        ROD(21, Material.FISHING_ROD, Material.ENCHANTED_BOOK),
        JOB(22, Material.EXPERIENCE_BOTTLE, Material.NETHER_STAR),
        PET(23, Material.LEAD, Material.NAME_TAG, Material.BONE, Material.HEART_OF_THE_SEA),
        MAHJONG(
                24,
                Material.BAMBOO,
                Material.LIME_DYE,
                Material.YELLOW_DYE,
                Material.RED_DYE,
                Material.OAK_SIGN,
                Material.OAK_DOOR,
                Material.GOLD_INGOT,
                Material.BOOK,
                Material.NETHER_STAR);

        private final int glyph;
        private final Material header;
        private final com.google.common.collect.ImmutableList<Material> entries;

        Theme(int glyph, Material header, Material... entries) {
            this.glyph = glyph;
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

    private ChoiceMenu(Component title, int rows, Theme theme) {
        super(title, rows);
        this.theme = theme;
        oneShot();
    }

    public static Menu fishDetail(Component title) {
        return new ChoiceMenu(title, 6, Theme.FISH);
    }

    Component decorate(Component title) {
        var inventory = getInventory();
        StringBuilder layer =
                new StringBuilder()
                        .append('\ue000')
                        .append((char) (0xe100 + theme.glyph))
                        .append('\ue001');
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) == null) continue;
            int column = slot % 9;
            int row = slot / 9;
            int style = slot == 13 || (theme == Theme.FISH && slot == 22) ? 0 : row == 5 ? 2 : 1;
            layer.append((char) (0xe010 + column))
                    .append((char) (0xe200 + row * 3 + style))
                    .append((char) (0xe020 + column));
        }
        return Component.empty()
                .append(
                        Component.text(
                                        layer.toString(),
                                        net.kyori.adventure.text.format.NamedTextColor.WHITE)
                                .font(net.kyori.adventure.key.Key.key("harbor", "story_panels"))
                                .shadowColor(net.kyori.adventure.text.format.ShadowColor.none()))
                .append(title.colorIfAbsent(net.kyori.adventure.text.format.NamedTextColor.WHITE));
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
