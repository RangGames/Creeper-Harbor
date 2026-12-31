package wiki.creeper.harbor.collection.display;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.collection.content.DisplayCaseRules;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.collection.display.DisplayCaseManager.PlotView;
import wiki.creeper.harbor.collection.display.DisplayCaseManager.SlotView;
import wiki.creeper.harbor.collection.service.CollectionManager;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.core.task.Tasks;

/** Tank controls, individual fish slots and the paged collection picker. */
final class DisplayCaseMenus {

    private static final int COLUMNS = 3;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final DisplayCaseManager manager;
    private final Plugin plugin;
    private final HarborApi api;
    private final Tasks tasks;
    private final ShopThemes themes;

    DisplayCaseMenus(
            DisplayCaseManager manager,
            Plugin plugin,
            HarborApi api,
            Tasks tasks,
            ShopThemes themes) {
        this.manager = manager;
        this.plugin = plugin;
        this.api = api;
        this.tasks = tasks;
        this.themes = themes;
    }

    /**
     * Visitor info: name, stars, size, first catch date and the owner's server rank, shown for a
     * few seconds only to the player who clicked.
     */
    void showInfo(Player player, PlotView view, int slot) {
        DisplaySlot row = view.rows.get(slot);
        SlotView sv = view.views.get(slot);
        if (row == null || sv == null || !DisplayCaseRules.slotOpen(slot, view.slotCount)) {
            api.messages().send(player, "collection.display.empty");
            return;
        }
        var _ = rank(view, row).thenAccept(rank -> info(player, view, sv, row, rank));
    }

    /** The owner's server rank this season for the displayed fish (0 = none). Main thread. */
    CompletableFuture<Integer> rank(PlotView view, DisplaySlot row) {
        if (row.quality() == 0) return CompletableFuture.completedFuture(0);
        SeasonId season = api.infra().season();
        UUID owner = view.plot.owner();
        return api.database()
                .async(c -> CollectionRepository.rank(c, row.fish(), season, "all", owner))
                .exceptionally(e -> 0)
                .thenApplyAsync(rank -> rank, tasks.main());
    }

    private void info(Player player, PlotView view, SlotView sv, DisplaySlot row, int rank) {
        if (!player.isOnline()
                || !player.getWorld().getName().equals(view.plot.world())
                || view.views.get(row.slot()) != sv
                || !row.equals(view.rows.get(row.slot()))
                || !sv.box.isValid()) return;
        spawnLabel(player, view, sv.label, infoLines(view, row, rank));
    }

    /** A label only {@code player} sees, removed after info_seconds. */
    private void spawnLabel(Player player, PlotView view, Location at, List<Component> lines) {
        World world = Bukkit.getWorld(view.plot.world());
        if (world == null) {
            return;
        }
        Component text = Component.join(JoinConfiguration.newlines(), lines);
        TextDisplay display =
                world.spawn(
                        at.clone(),
                        TextDisplay.class,
                        e -> {
                            e.setPersistent(false);
                            e.setVisibleByDefault(false);
                            e.setBillboard(Display.Billboard.CENTER);
                            e.text(text);
                        });
        player.showEntity(plugin, display);
        var _ = tasks.later(manager.rules().infoSeconds() * 20L, display::remove);
    }

    // ------------------------------------------------------------------ larger tanks

    /**
     * Lines for a tank holding several fish: owner, then one line per slot (name, size, stars;
     * empty or locked), and an edit hint for editors.
     */
    List<Component> tankLines(PlotView view, SlotView sv, boolean editor) {
        MessageService msg = api.messages();
        List<Component> lines = new ArrayList<>();
        lines.add(
                msg.get(
                        "collection.display.tank_title",
                        Placeholder.unparsed("owner", view.plot.ownerName())));
        int n = 0;
        for (int slot : sv.mates) {
            n++;
            lines.add(tankLine(view, slot, n));
        }
        if (editor) {
            lines.add(msg.get("collection.display.tank_hint_edit"));
        }
        return lines;
    }

    private Component tankLine(PlotView view, int slot, int n) {
        MessageService msg = api.messages();
        TagResolver num = Placeholder.unparsed("n", String.valueOf(n));
        if (!DisplayCaseRules.slotOpen(slot, view.slotCount)) {
            return msg.get("collection.display.tank_line_locked", num);
        }
        DisplaySlot row = view.rows.get(slot);
        if (row == null) {
            return msg.get("collection.display.tank_line_empty", num);
        }
        return msg.get(
                "collection.display.tank_line",
                num,
                Placeholder.unparsed("name", fishName(row)),
                Placeholder.unparsed("size", CollectionManager.fmt(row.size())),
                QualityStars.placeholder(
                        api,
                        "quality",
                        row.quality() == 0
                                ? ""
                                : Quality.of(Math.clamp(row.quality(), 1, 5)).display()));
    }

    /** Visitor click on a tank holding several fish: its lines for a few seconds. */
    void showTankInfo(Player player, PlotView view, SlotView sv) {
        spawnLabel(player, view, sv.label, tankLines(view, sv, false));
    }

    static int choicePosition(int count, int index) {
        return 9 * (1 + index / 2)
                + (index == count - 1 && count % 2 == 1 ? 4 : 2 + 4 * (index % 2));
    }

    private Component themeLabel(@Nullable HarborId theme) {
        return api.messages()
                .get("collection.display.theme_labels." + (theme == null ? "sand" : theme.name()));
    }

    void openTank(Player player, PlotView view, List<Integer> slots) {
        MessageService msg = api.messages();
        int head = slots.getFirst();
        int rows = 2 + (slots.size() + 1) / 2;
        Menu menu = new Menu(msg.get("collection.display.tank_menu_title"), rows);
        var label = themeLabel(view.tankThemes.get(head));
        menu.caption(
                0,
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(
                                msg.get(
                                        "collection.display.tank_summary",
                                        Placeholder.unparsed("count", String.valueOf(slots.size())),
                                        Placeholder.component("theme", label))));
        for (int i = 0; i < slots.size(); i++) {
            int slot = slots.get(i);
            boolean open = DisplayCaseRules.slotOpen(slot, view.slotCount);
            var icon =
                    named(
                            open ? Material.TROPICAL_FISH : Material.BARRIER,
                            msg.get(
                                    "collection.display.tank_choice",
                                    Placeholder.unparsed("n", String.valueOf(i + 1))));
            lore(icon, List.of(tankLine(view, slot, i + 1)));
            menu.button(
                    choicePosition(slots.size(), i),
                    icon,
                    edit(player, view, slot, () -> openEditor(player, view, slot)));
        }
        var style = named(Material.PRISMARINE_CRYSTALS, msg.get("collection.display.menu_theme"));
        lore(style, List.of(label));
        menu.button(
                (rows - 1) * 9 + 4,
                style,
                edit(player, view, head, () -> openThemePicker(player, view, head)));
        menu.open(player);
    }

    private String fishName(DisplaySlot row) {
        return (row.yoonseul() ? "✦ " : "")
                + api.content()
                        .snapshot()
                        .get(FishDef.TYPE, row.fish().id())
                        .map(FishDef::name)
                        .orElseGet(() -> ContentNames.plain(row.fish().id()));
    }

    /** Info lines: name and owner, size and stars, first catch date, server rank. */
    List<Component> infoLines(PlotView view, DisplaySlot row, int rank) {
        MessageService msg = api.messages();
        String name = fishName(row);
        List<Component> lines = new ArrayList<>();
        lines.add(
                msg.get(
                        "collection.display.info_name",
                        Placeholder.unparsed("name", name),
                        Placeholder.unparsed("owner", view.plot.ownerName())));
        lines.add(
                msg.get(
                        "collection.display.info_size",
                        Placeholder.unparsed("size", CollectionManager.fmt(row.size())),
                        QualityStars.placeholder(
                                api,
                                "quality",
                                row.quality() == 0
                                        ? ""
                                        : Quality.of(Math.clamp(row.quality(), 1, 5)).display())));
        lines.add(
                msg.get(
                        row.quality() == 0
                                ? "collection.display.fleet_date"
                                : "collection.display.info_date",
                        Placeholder.unparsed(
                                "date",
                                DATE.withZone(api.time().zone()).format(row.firstCaught()))));
        if (row.quality() == 0) return lines;
        lines.add(
                rank > 0
                        ? msg.get(
                                "collection.display.info_rank",
                                Placeholder.unparsed("rank", String.valueOf(rank)))
                        : msg.get("collection.display.info_no_rank"));
        return lines;
    }

    // ------------------------------------------------------------------ edit menu

    /** Capture the physical slot incarnation, even if a replacement uses the same slot number. */
    private Menu.ClickHandler edit(Player player, PlotView view, int slot, Runnable action) {
        return edit(player, view, slot, view.revision(slot), action);
    }

    private Menu.ClickHandler edit(
            Player player, PlotView view, int slot, long revision, Runnable action) {
        return event -> {
            if (!(event.getInventory().getHolder(false) instanceof Menu menu)) return;
            menu.afterClick(
                    player,
                    () -> {
                        if (!manager.current(view, slot, revision)) {
                            player.closeInventory();
                            api.messages().send(player, "collection.display.changed_tank");
                        } else if (!manager.canEdit(player, view, slot)) {
                            player.closeInventory();
                            api.messages().send(player, "collection.display.no_permission");
                        } else action.run();
                    });
        };
    }

    void openEditor(Player player, PlotView view, int slot) {
        MessageService msg = api.messages();
        if (!DisplayCaseRules.slotOpen(slot, view.slotCount)) {
            api.messages()
                    .send(
                            player,
                            "collection.display.slot_locked",
                            Placeholder.unparsed("count", String.valueOf(view.slotCount)));
            return;
        }
        var sv = view.views.get(slot);
        if (sv == null) return;
        var slots = sv.mates;
        Menu menu =
                new Menu(
                        msg.get(
                                "collection.display.tank_choice",
                                Placeholder.unparsed("n", String.valueOf(slots.indexOf(slot) + 1))),
                        3);
        var fish = view.rows.get(slot);
        menu.caption(
                0,
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(
                                fish == null
                                        ? msg.get("collection.display.empty_slot")
                                        : Component.text(fishName(fish))));
        var held = player.getInventory().getItemInMainHand().clone();
        if (view.plot.owner().equals(player.getUniqueId())
                && api.items().read(held).orElse(null)
                        instanceof wiki.creeper.harbor.core.api.HarborItem.Fish rare
                && rare.yoonseul()) {
            menu.button(
                    13,
                    held,
                    edit(
                            player,
                            view,
                            slot,
                            () -> {
                                player.closeInventory();
                                api.dialogs()
                                        .confirm(
                                                player,
                                                Component.text("윤슬 개체 전시"),
                                                List.of(
                                                        held.effectiveName(),
                                                        Component.text(
                                                                "이 칸에 맡길까요? 회수할 때 원래 개체가 우편으로 돌아와요.")),
                                                Component.text("전시하기"),
                                                Component.text("취소"),
                                                ok -> {
                                                    if (ok && player.isOnline())
                                                        manager.deposit(
                                                                player,
                                                                view.plot.plotId(),
                                                                slot,
                                                                held);
                                                });
                            }));
        }
        menu.button(
                11,
                named(Material.TROPICAL_FISH, msg.get("collection.display.menu_fish")),
                edit(player, view, slot, () -> openFishPicker(player, view, slot, menu)));
        menu.button(
                15,
                named(Material.BARRIER, msg.get("collection.display.menu_clear")),
                edit(
                        player,
                        view,
                        slot,
                        () -> {
                            if (!view.rows.containsKey(slot)) {
                                msg.send(player, "collection.display.empty");
                                return;
                            }
                            player.closeInventory();
                            var _ = manager.clear(player, view.plot.plotId(), slot);
                        }));
        menu.button(
                22,
                named(Material.ARROW, msg.get("collection.display.back")),
                edit(player, view, slot, () -> openTank(player, view, slots)));
        menu.open(player);
    }

    private void openFishPicker(Player player, PlotView view, int slot, Menu origin) {
        long plotId = view.plot.plotId();
        long revision = view.revision(slot);
        var _ =
                manager.selection(view.plot.owner())
                        .thenAccept(
                                selection -> {
                                    var collection = selection.entries();
                                    if (!origin.showing(player)
                                            || !manager.current(view, slot, revision)
                                            || !manager.canEdit(player, view, slot)) return;
                                    List<FishDef> fish = new ArrayList<>();
                                    for (FishId id : collection.keySet()) {
                                        api.content()
                                                .snapshot()
                                                .get(FishDef.TYPE, id.id())
                                                .filter(f -> !f.releaseOnly())
                                                .ifPresent(fish::add);
                                    }
                                    if (fish.isEmpty()) {
                                        api.messages()
                                                .send(
                                                        player,
                                                        selection.fleet()
                                                                ? "collection.display.no_fleet_fish"
                                                                : "collection.display.no_collection");
                                        return;
                                    }
                                    fish.sort(Comparator.comparingInt(FishDef::no));
                                    MessageService msg = api.messages();
                                    new PagedMenu<>(
                                                    msg.get(
                                                            selection.fleet()
                                                                    ? "collection.display.pick_fleet"
                                                                    : "collection.display.pick_title"),
                                                    6,
                                                    fish,
                                                    f ->
                                                            new PagedMenu.Entry(
                                                                    icon(f, collection.get(f.id())),
                                                                    edit(
                                                                            player,
                                                                            view,
                                                                            slot,
                                                                            revision,
                                                                            () -> {
                                                                                player
                                                                                        .closeInventory();
                                                                                var _ =
                                                                                        manager.set(
                                                                                                player,
                                                                                                plotId,
                                                                                                slot,
                                                                                                f
                                                                                                        .id());
                                                                            })),
                                                    named(
                                                            Material.ARROW,
                                                            msg.get("collection.menu.previous")),
                                                    named(
                                                            Material.ARROW,
                                                            msg.get("collection.menu.next")))
                                            .show(player, 0);
                                });
    }

    private void openThemePicker(Player player, PlotView view, int slot) {
        var sv = view.views.get(slot);
        if (sv == null) return;
        var rules = manager.rules();
        var msg = api.messages();
        List<DisplayCaseRules.Theme> options = new ArrayList<>();
        options.add(rules.defaultTheme());
        options.addAll(rules.themes());
        int rows = 2 + (options.size() + COLUMNS - 1) / COLUMNS;
        Menu menu = new Menu(msg.get("collection.display.theme_title"), rows);
        for (int i = 0; i < options.size(); i++) {
            var t = options.get(i);
            HarborId id = t.cosmetic();
            boolean locked = id != null && !t.builtin() && !themes.owns(view.plot.owner(), id);
            Component label = themeLabel(id);
            Component hint =
                    msg.get(
                            locked && id != null
                                    ? "collection.display.obtain." + id.name()
                                    : "collection.display.theme_hint");
            var button =
                    named(
                            locked
                                    ? Material.BARRIER
                                    : Optional.ofNullable(Material.matchMaterial(t.floor()))
                                            .filter(Material::isItem)
                                            .orElse(Material.SAND),
                            locked
                                    ? msg.get(
                                            "collection.display.locked",
                                            Placeholder.component("theme", label))
                                    : label);
            lore(button, List.of(hint));
            int pos = 9 * (1 + i / COLUMNS) + 1 + 3 * (i % COLUMNS);
            menu.selected(pos, java.util.Objects.equals(view.tankThemes.get(slot), id));
            menu.button(
                    pos,
                    button,
                    edit(
                            player,
                            view,
                            slot,
                            () -> {
                                if (locked) {
                                    player.sendMessage(hint);
                                    return;
                                }
                                player.closeInventory();
                                var _ = manager.setTheme(player, view.plot.plotId(), slot, id);
                            }));
        }
        menu.button(
                (rows - 1) * 9 + 4,
                named(Material.ARROW, msg.get("collection.display.back")),
                edit(player, view, slot, () -> openTank(player, view, sv.mates)));
        menu.open(player);
    }

    private ItemStack icon(FishDef fish, @Nullable CollectionEntry entry) {
        String baseItem =
                api.content()
                        .snapshot()
                        .single(Balance.TYPE)
                        .string("items.fish_base_item")
                        .orElse("minecraft:cod");
        Material material =
                Optional.ofNullable(Material.matchMaterial(baseItem)).orElse(Material.COD);
        ItemStack stack = ItemStack.of(material);
        ItemModels.apply(stack, fish.model());
        stack.setData(
                DataComponentTypes.ITEM_NAME,
                api.messages()
                        .get(
                                "item.name." + fish.grade().key(),
                                Placeholder.unparsed("name", fish.name())));
        if (entry != null) {
            lore(
                    stack,
                    List.of(
                            api.messages()
                                    .get(
                                            entry.bestQuality() == 0
                                                    ? "collection.display.fleet_lore"
                                                    : "collection.display.pick_lore",
                                            Placeholder.unparsed(
                                                    "size", CollectionManager.fmt(entry.maxSize())),
                                            QualityStars.placeholder(
                                                    api,
                                                    "quality",
                                                    Quality.of(
                                                                    Math.clamp(
                                                                            entry.bestQuality(),
                                                                            1,
                                                                            5))
                                                            .display())),
                            Component.empty(),
                            api.messages().get("collection.display.pick_hint")));
        }
        return stack;
    }

    /** Sets the lore lines, italics off. */
    private static void lore(ItemStack stack, List<Component> lines) {
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        lines.stream()
                                .map(
                                        c ->
                                                c.decorationIfAbsent(
                                                        TextDecoration.ITALIC,
                                                        TextDecoration.State.FALSE))
                                .toList()));
    }

    private static ItemStack named(Material material, Component name) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        return stack;
    }
}
