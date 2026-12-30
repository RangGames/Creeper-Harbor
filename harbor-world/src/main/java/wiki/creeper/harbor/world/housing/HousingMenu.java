package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.PortMenu;
import wiki.creeper.harbor.core.gui.PortMenu.Frame;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Owner hub, guest shortcuts and goal details. */
final class HousingMenu extends DockMenuBase {
    final DockDirectory directory;
    final DockPeople people;
    private final PlotStore store;
    private final PlotActions actions;
    private final PlotSettings settings;
    private final PlotPresence presence;
    private final PlotGuestbook guestbook;
    private final PlotExpansion expansion;
    private Consumer<Player> buildingTool = p -> {};
    private Consumer<Player> shop = p -> {};

    HousingMenu(
            WorldKit kit,
            HousingManager housing,
            PlotStore store,
            PlotActions actions,
            PlotSettings settings,
            PlotPresence presence,
            PlotGuestbook guestbook,
            PlotExpansion expansion) {
        super(kit, housing);
        directory = new DockDirectory(kit, housing);
        people = new DockPeople(kit, housing, actions, settings, presence);
        this.store = store;
        this.actions = actions;
        this.settings = settings;
        this.presence = presence;
        this.guestbook = guestbook;
        this.expansion = expansion;
    }

    void useDecor(Consumer<Player> buildingTool, Consumer<Player> shop) {
        this.buildingTool = buildingTool;
        this.shop = shop;
    }

    // ------------------------------------------------------------------ hub

    /** /부두 메뉴: the visitor menu inside someone else's plot, otherwise the owner hub. */
    void hub(Player player) {
        if (store.isHousingWorld(player.getWorld())) {
            var here = store.stateAt(WorldKit.loc(player));
            if (here.isPresent() && !here.get().info.owner().equals(player.getUniqueId())) {
                visitorHub(player, here.get());
                return;
            }
        }
        PlotState own = store.ofOwner(player.getUniqueId());
        if (own == null) {
            // Load first (a returning player may simply not be cached yet)
            var _ =
                    housing.loadOwner(player.getUniqueId())
                            .thenAccept(s -> showHub(player, s.orElse(null)));
            return;
        }
        showHub(player, own);
    }

    private ItemStack infoIcon(PlotState own) {
        var msg = kit.api().messages();
        PlotInfo p = own.info;
        List<Component> info = new ArrayList<>();
        info.add(kit.api().messages().get("world.housing.island." + p.theme()));
        info.add(t("level", levelTags(progressOf(own))));
        info.add(t("info.owner", Placeholder.unparsed("owner", p.ownerName())));
        info.add(t("info.size", Placeholder.unparsed("size", String.valueOf(p.size()))));
        info.add(
                t(
                        "info.stats",
                        Placeholder.unparsed("likes", String.valueOf(p.likes())),
                        Placeholder.unparsed("visits", String.valueOf(own.profile.visits()))));
        info.add(
                t(
                        "info.policy",
                        Placeholder.component(
                                "policy",
                                msg.get("world.housing.policy." + p.visitPolicy().key()))));
        if (!own.profile.greeting().isEmpty()) {
            info.add(t("info.greeting", Placeholder.unparsed("greeting", own.profile.greeting())));
        }
        return head(
                Icons.of(
                        Material.PLAYER_HEAD,
                        t("info.name", Placeholder.unparsed("name", presence.displayName(own))),
                        info),
                p.owner());
    }

    private void showHub(Player player, @Nullable PlotState own) {
        if (!player.isOnline()) {
            return;
        }
        if (own == null || own.info.theme().equals("default")) {
            PortMenu menu = new PortMenu(Frame.DOCK_START, "", "");
            menu.onBack(() -> hub(player));
            menu.area(
                    9, 6, 2, icon(Material.OAK_SAPLING, "none"), e -> close(player, housing::home));
            shortcuts(menu, player);
            menu.area(
                    15,
                    3,
                    2,
                    icon(Material.NETHER_STAR, "ranking"),
                    e -> housing.browse(player, "성장", 1));
            menu.area(
                    51,
                    3,
                    1,
                    icon(Material.IRON_DOOR, "leave"),
                    e -> close(player, housing::leave));
            menu.area(
                    45,
                    6,
                    1,
                    icon(Material.COMPASS, "browse"),
                    e -> browse(player, ProfileRepository.Sort.WEEK, 0));
            menu.guide(GuideTopic.DOCK).open(player);
            return;
        }

        int level = progressOf(own).level();
        String badge = PlainTextComponentSerializer.plainText().serialize(t("badge.l" + level));
        PortMenu menu =
                new PortMenu(
                        Frame.DOCK_OWNER,
                        PortMenu.heading(presence.displayName(own), "Lv." + level + "  " + badge),
                        "");
        menu.onBack(() -> hub(player));
        menu.area(0, 9, 1, infoIcon(own), e -> showProgress(player, own));
        shortcuts(menu, player);
        menu.area(
                9,
                3,
                1,
                icon(Material.NETHER_STAR, "progress", levelTags(progressOf(own))),
                e -> showProgress(player, own));
        menu.area(15, 3, 1, icon(Material.FILLED_MAP, "activity"), e -> activity(player));
        // Bottom row: travel
        menu.area(46, 2, 1, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.area(
                48,
                2,
                1,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.area(
                50,
                2,
                1,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.area(52, 2, 1, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        int next = expansion.nextSize(own.info.size());
        menu.area(
                12,
                3,
                1,
                next < 0
                        ? icon(
                                Material.GOLD_BLOCK,
                                "expand_max",
                                Placeholder.unparsed("size", "" + own.info.size()))
                        : icon(
                                Material.GOLD_INGOT,
                                "expand",
                                Placeholder.unparsed("from", String.valueOf(own.info.size())),
                                Placeholder.unparsed("to", String.valueOf(next)),
                                Placeholder.unparsed(
                                        "price", String.valueOf(expansion.price(next)))),
                next < 0 ? null : e -> close(player, expansion::ask));
        // Row 2: decor and guestbook
        menu.area(
                18,
                3,
                1,
                icon(Material.IRON_PICKAXE, "building_tool"),
                e -> close(player, buildingTool));
        menu.area(21, 3, 1, icon(Material.EMERALD, "shop"), e -> shop.accept(player));
        menu.area(24, 3, 1, icon(Material.FEATHER, "guestbook"), e -> guestbook.open(player));

        menu.area(27, 3, 1, icon(Material.NAME_TAG, "appearance"), e -> appearance(player, own));
        menu.area(
                30,
                3,
                1,
                icon(
                        Material.OAK_FENCE_GATE,
                        "access",
                        Placeholder.unparsed("builders", "" + own.info.members().size()),
                        Placeholder.unparsed("visitors", "" + people.visitors(own).size())),
                e -> access(player, own));
        menu.area(
                33,
                3,
                1,
                icon(Material.GOLDEN_HELMET, "ranking"),
                e -> housing.browse(player, "성장", 1));
        menu.guide(GuideTopic.DOCK).open(player);
    }

    private void appearance(Player player, PlotState own) {
        var msg = kit.api().messages();
        PlotProfile pr = own.profile;
        Menu menu = new Menu(t("appearance.name"), 4);
        menu.band(0).band(3);
        menu.button(4, infoIcon(own), null);
        menu.button(
                11,
                icon(
                        Material.NAME_TAG,
                        "name",
                        Placeholder.unparsed("name", presence.displayName(own))),
                e -> close(player, p -> settings.askText(p, true)));
        menu.button(
                13,
                icon(
                        Material.WRITABLE_BOOK,
                        "greeting",
                        Placeholder.unparsed(
                                "greeting", pr.greeting().isEmpty() ? "-" : pr.greeting())),
                e -> close(player, p -> settings.askText(p, false)));
        menu.button(
                20,
                hinted(
                        Material.CLOCK,
                        "time",
                        List.of("next", "previous"),
                        Placeholder.component(
                                "value", msg.get("world.housing.time." + pr.time().key()))),
                e -> {
                    settings.cycle(player, true, e.getClick() == ClickType.RIGHT ? -1 : 1);
                    own.afterSave(menu.ifOpen(player, () -> appearance(player, own)));
                });
        menu.button(
                22,
                hinted(
                        Material.WATER_BUCKET,
                        "weather",
                        List.of("cycle"),
                        Placeholder.component(
                                "value", msg.get("world.housing.weather." + pr.weather().key()))),
                e -> {
                    settings.cycle(player, false, 1);
                    own.afterSave(menu.ifOpen(player, () -> appearance(player, own)));
                });
        menu.button(15, icon(Material.ENDER_PEARL, "spawn"), e -> close(player, housing::setSpawn));
        menu.button(
                24,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));

        menu.button(31, icon(Material.ARROW, "back"), e -> hub(player));
        menu.guide(GuideTopic.DOCK).open(player);
    }

    private void access(Player player, PlotState own) {
        var msg = kit.api().messages();
        PlotProfile pr = own.profile;
        Menu menu = new Menu(t("access.name"), 4);
        menu.band(0).band(3);
        menu.button(4, infoIcon(own), null);
        // Visitor policy and team management
        menu.button(
                11,
                icon(
                        Material.OAK_FENCE_GATE,
                        "policy",
                        Placeholder.component(
                                "policy",
                                msg.get("world.housing.policy." + own.info.visitPolicy().key()))),
                e -> close(player, actions::settings));
        menu.button(15, icon(Material.LEVER, "flags"), e -> flagsMenu(player, own));
        menu.button(
                20,
                hinted(
                        Material.BRICKS,
                        "builders",
                        List.of("manage"),
                        Placeholder.unparsed("count", "" + own.info.members().size())),
                e -> people.people(player, own, false, 0));
        menu.button(
                22,
                hinted(
                        Material.BARRIER,
                        "bans",
                        List.of("manage"),
                        Placeholder.unparsed("count", "" + pr.banned().size())),
                e -> people.people(player, own, true, 0));
        menu.button(
                24,
                icon(
                        Material.SPYGLASS,
                        "visitors",
                        Placeholder.unparsed("count", "" + people.visitors(own).size())),
                e -> people.visitorsMenu(player, own, 0));

        menu.button(31, icon(Material.ARROW, "back"), e -> hub(player));
        menu.guide(GuideTopic.DOCK).open(player);
    }

    /** Menu inside someone else's plot: like, guestbook, info, border, leave. */
    private void visitorHub(Player player, PlotState here) {
        boolean builder = here.info.canBuild(player.getUniqueId());
        PortMenu menu =
                new PortMenu(
                        builder ? Frame.DOCK_BUILDER : Frame.DOCK_GUEST,
                        PortMenu.heading(presence.displayName(here), builder ? "공동 건축" : "방문 중"),
                        "");
        menu.area(0, 9, 1, infoIcon(here), null);
        if (builder) {
            menu.area(
                    36,
                    3,
                    1,
                    icon(Material.IRON_PICKAXE, "building_tool"),
                    e -> close(player, buildingTool));
            menu.area(39, 6, 1, icon(Material.EMERALD, "shop"), e -> shop.accept(player));
        }
        menu.area(
                27,
                3,
                1,
                icon(Material.NETHER_STAR, "ranking"),
                e -> housing.browse(player, "성장", 1));
        // Middle row: what a visitor can do here
        menu.area(9, 3, 2, icon(Material.PINK_TULIP, "like"), e -> close(player, actions::like));
        menu.area(12, 3, 2, icon(Material.FEATHER, "write"), e -> close(player, guestbook::ask));
        menu.area(15, 3, 2, icon(Material.BOOK, "read"), e -> guestbook.open(player));
        menu.area(
                30,
                6,
                1,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));
        // Bottom row: travel, in the same order as the owner hub
        menu.area(46, 2, 1, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.area(
                48,
                2,
                1,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.area(
                50,
                2,
                1,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.area(52, 2, 1, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        menu.guide(GuideTopic.VISITS).open(player);
    }

    /** What visitors may use in my plot. */
    private void flagsMenu(Player player, PlotState own) {
        Menu menu = new Menu(t("flags_title"), 3);
        menu.band(2);
        Material[] icons = {Material.OAK_DOOR, Material.STONE_BUTTON, Material.NOTE_BLOCK};
        int slot = 11;
        for (int i = 0; i < PlotProfile.FLAGS.size(); i++) {
            int flag = PlotProfile.FLAGS.get(i);
            boolean on = own.profile.visitorsMay(flag);
            menu.caption(slot, Boolean.toString(on));
            String key = PlotProfile.flagKey(flag);
            menu.button(
                    slot,
                    Icons.of(
                            icons[i],
                            kit.api().messages().get("world.housing.flag." + key),
                            List.of(
                                    t(on ? "flag_on" : "flag_off"),
                                    t("flag_tip." + key),
                                    Component.empty(),
                                    t("hint.toggle"))),
                    e -> {
                        settings.toggleFlag(player, flag);
                        own.afterSave(menu.ifOpen(player, () -> flagsMenu(player, own)));
                    });
            slot += 2;
        }
        menu.button(22, icon(Material.ARROW, "back"), e -> access(player, own));
        menu.guide(GuideTopic.DOCK).open(player);
    }

    void randomVisit(Player player) {
        directory.randomVisit(player);
    }

    void browse(Player player, ProfileRepository.Sort sort, int page) {
        directory.browse(player, sort, page);
    }

    private void shortcuts(PortMenu menu, Player player) {
        menu.area(36, 3, 1, icon(Material.BRICKS, "team"), e -> housing.browse(player, "협업", 1));
        menu.area(39, 3, 1, icon(Material.CLOCK, "recent"), e -> housing.browse(player, "최근", 1));
        menu.area(
                42, 3, 1, icon(Material.PINK_TULIP, "liked"), e -> housing.browse(player, "추천", 1));
    }

    private DockProgress progressOf(PlotState own) {
        return ProfileRepository.progress(
                kit.balance(),
                own.profile.name(),
                own.profile.greeting(),
                own.anchors.size(),
                own.info.size(),
                own.profile.visits(),
                own.info.likes());
    }

    void progress(Player player) {
        withOwner(player, own -> showProgress(player, own));
    }

    void activity(Player player) {
        withOwner(player, own -> directory.activity(player));
    }

    private void withOwner(Player player, Consumer<PlotState> action) {
        var _ =
                housing.loadOwner(player.getUniqueId())
                        .thenAccept(
                                result -> {
                                    if (player.isOnline())
                                        result.ifPresentOrElse(action, () -> showHub(player, null));
                                });
    }

    private void showProgress(Player player, PlotState own) {
        DockProgress progress = progressOf(own);
        Menu menu = new Menu(t("goals.title", levelTags(progress)), 5);
        menu.band(0).band(4);
        menu.button(4, infoIcon(own), null);
        int[] slots = {11, 13, 15, 20, 22, 24};
        int i = 0;
        for (var goal : progress.goals()) {
            Material material =
                    switch (goal.key()) {
                        case "name" -> Material.NAME_TAG;
                        case "greeting" -> Material.WRITABLE_BOOK;
                        case "tank" -> Material.TROPICAL_FISH_BUCKET;
                        case "size" -> Material.GOLD_INGOT;
                        case "visits" -> Material.SPYGLASS;
                        default -> Material.PINK_TULIP;
                    };
            String key = "goals." + goal.key();
            ItemStack icon =
                    Icons.of(
                            material,
                            t(key + ".name"),
                            List.of(
                                    t(
                                            goal.done() ? "goals.done" : "goals.todo",
                                            Placeholder.unparsed("value", "" + goal.value()),
                                            Placeholder.unparsed("target", "" + goal.target())),
                                    t(key + ".lore")));
            menu.selected(slots[i], goal.done());
            if (goal.done()) icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            menu.button(
                    slots[i++],
                    icon,
                    e -> {
                        switch (goal.key()) {
                            case "name" -> close(player, p -> settings.askText(p, true));
                            case "greeting" -> close(player, p -> settings.askText(p, false));
                            case "tank" -> shop.accept(player);
                            case "size" -> close(player, expansion::ask);
                            case "visits" -> close(player, actions::settings);
                            default -> activity(player);
                        }
                    });
        }
        menu.button(
                31, icon(Material.NETHER_STAR, "ranking"), e -> housing.browse(player, "성장", 1));
        menu.button(40, icon(Material.ARROW, "back"), e -> hub(player));
        menu.guide(GuideTopic.DOCK).open(player);
    }
}
