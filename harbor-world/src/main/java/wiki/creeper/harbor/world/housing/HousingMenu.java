package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Housing chest menus (proposed): the /부두 메뉴 hub, the public plot browser (/부두 둘러보기), co-builder
 * and ban lists, and the visitors present. Main thread only.
 *
 * <p>Layout. The hub has the plot's information in the top row, then one row per group (how the
 * plot looks, decor and guestbook, people), an empty row, and travel in the bottom row (my plot ·
 * browse · random visit · leave); the visitor menu has the same top and bottom rows around one row
 * of actions. The lists (browser, co-builders, bans, visitors) hold their entries in the middle
 * four rows in 7 columns with a margin on both sides; the browser has its sort tabs in the top row
 * (the selected one glints and is prefixed "▶"), and the bottom row has the controls between the
 * paging arrows. The page is in the title. No filler panes.
 */
final class HousingMenu {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;
    private static final int BROWSE_LIMIT = 270;

    /** Sort tabs of the browser, spread over the top row. */
    private static final int[] SORT_SLOTS = {1, 3, 5, 7};

    private final WorldKit kit;
    private final HousingManager housing;
    private final PlotStore store;
    private final PlotActions actions;
    private final PlotSettings settings;
    private final PlotPresence presence;
    private final PlotGuestbook guestbook;
    private final PlotExpansion expansion;
    private Consumer<Player> palette = p -> {};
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
        this.kit = kit;
        this.housing = housing;
        this.store = store;
        this.actions = actions;
        this.settings = settings;
        this.presence = presence;
        this.guestbook = guestbook;
        this.expansion = expansion;
    }

    void useDecor(Consumer<Player> palette, Consumer<Player> shop) {
        this.palette = palette;
        this.shop = shop;
    }

    private Component t(String key, TagResolver... r) {
        return kit.api().messages().get("world.housing.menu." + key, r);
    }

    private List<Component> lore(String key, TagResolver... r) {
        List<Component> out = new ArrayList<>();
        out.add(t(key, r));
        return out;
    }

    private ItemStack icon(Material m, String key, TagResolver... r) {
        return Icons.of(m, t(key + ".name", r), lore(key + ".lore", r));
    }

    /** An icon whose lore is its description, an empty line and then the click hints. */
    private ItemStack hinted(Material m, String key, List<String> hints, TagResolver... r) {
        List<Component> lines = lore(key + ".lore", r);
        lines.add(Component.empty());
        for (String hint : hints) {
            lines.add(t("hint." + hint));
        }
        return Icons.of(m, t(key + ".name", r), lines);
    }

    /** A paging arrow: the name only. */
    private ItemStack arrow(String key) {
        return Icons.of(Material.ARROW, t(key + ".name"), List.of());
    }

    /** Title placeholders of a paged list: the page (from 1) and the page count. */
    private static TagResolver[] pageTags(int page, int pages) {
        return new TagResolver[] {
            Placeholder.unparsed("page", String.valueOf(page + 1)),
            Placeholder.unparsed("pages", String.valueOf(pages))
        };
    }

    private static ItemStack head(ItemStack stack, UUID uuid) {
        stack.setData(
                DataComponentTypes.PROFILE,
                ResolvableProfile.resolvableProfile().uuid(uuid).build());
        return stack;
    }

    private void close(Player player, Consumer<Player> then) {
        player.closeInventory();
        then.accept(player);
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
        var msg = kit.api().messages();
        Menu menu = new Menu(t("hub_title"), 6);
        // Going back to the hub draws it again: its buttons cycle from the values shown
        menu.onBack(() -> hub(player));
        menu.band(0).band(5);
        if (own == null) {
            menu.button(22, icon(Material.OAK_SAPLING, "none"), e -> close(player, housing::home));
            menu.button(
                    49,
                    icon(Material.COMPASS, "browse"),
                    e -> browse(player, ProfileRepository.Sort.WEEK, 0));
            menu.open(player);
            return;
        }
        PlotProfile pr = own.profile;
        menu.button(4, infoIcon(own), null);
        // Bottom row: travel
        menu.button(46, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.button(
                48,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.button(
                50,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.button(52, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        // Row 1: how the plot looks
        menu.button(
                10,
                icon(
                        Material.NAME_TAG,
                        "name",
                        Placeholder.unparsed("name", presence.displayName(own))),
                e -> close(player, p -> settings.askText(p, true)));
        menu.button(
                11,
                icon(
                        Material.WRITABLE_BOOK,
                        "greeting",
                        Placeholder.unparsed(
                                "greeting", pr.greeting().isEmpty() ? "-" : pr.greeting())),
                e -> close(player, p -> settings.askText(p, false)));
        menu.button(
                12,
                hinted(
                        Material.CLOCK,
                        "time",
                        List.of("next", "previous"),
                        Placeholder.component(
                                "value", msg.get("world.housing.time." + pr.time().key()))),
                e -> {
                    settings.setTime(
                            player, pr.time().cycle(e.getClick() == ClickType.RIGHT ? -1 : 1));
                    var _ = kit.tasks().later(3, menu.ifOpen(player, () -> hub(player)));
                });
        menu.button(
                13,
                hinted(
                        Material.WATER_BUCKET,
                        "weather",
                        List.of("cycle"),
                        Placeholder.component(
                                "value", msg.get("world.housing.weather." + pr.weather().key()))),
                e -> {
                    settings.setWeather(player, pr.weather().cycle(1));
                    var _ = kit.tasks().later(3, menu.ifOpen(player, () -> hub(player)));
                });
        menu.button(14, icon(Material.ENDER_PEARL, "spawn"), e -> close(player, housing::setSpawn));
        menu.button(
                15,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));
        int next = expansion.nextSize(own.info.size());
        menu.button(
                16,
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
        menu.button(20, icon(Material.CHEST, "palette"), e -> palette.accept(player));
        menu.button(22, icon(Material.EMERALD, "shop"), e -> shop.accept(player));
        menu.button(24, icon(Material.FEATHER, "guestbook"), e -> guestbook.open(player));
        // Row 3: people
        menu.button(
                29,
                icon(
                        Material.OAK_FENCE_GATE,
                        "policy",
                        Placeholder.component(
                                "policy",
                                msg.get("world.housing.policy." + own.info.visitPolicy().key()))),
                e -> close(player, actions::settings));
        menu.button(30, icon(Material.LEVER, "flags"), e -> flagsMenu(player, own));
        menu.button(
                31,
                hinted(
                        Material.BRICKS,
                        "builders",
                        List.of("manage"),
                        Placeholder.unparsed("count", "" + own.info.members().size())),
                e -> people(player, own, false, 0));
        menu.button(
                32,
                hinted(
                        Material.BARRIER,
                        "bans",
                        List.of("manage"),
                        Placeholder.unparsed("count", "" + pr.banned().size())),
                e -> people(player, own, true, 0));
        menu.button(
                33,
                icon(
                        Material.SPYGLASS,
                        "visitors",
                        Placeholder.unparsed("count", "" + visitors(own).size())),
                e -> visitorsMenu(player, own, 0));
        menu.open(player);
    }

    /** Menu inside someone else's plot: like, guestbook, info, border, leave. */
    private void visitorHub(Player player, PlotState here) {
        Menu menu =
                new Menu(
                        t("visit_title", Placeholder.unparsed("name", presence.displayName(here))),
                        3);
        menu.band(0).band(2);
        menu.button(4, infoIcon(here), null);
        // Middle row: what a visitor can do here
        menu.button(10, icon(Material.PINK_TULIP, "like"), e -> close(player, actions::like));
        menu.button(12, icon(Material.FEATHER, "write"), e -> close(player, guestbook::ask));
        menu.button(14, icon(Material.BOOK, "read"), e -> guestbook.open(player));
        menu.button(
                16,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));
        // Bottom row: travel, in the same order as the owner hub
        menu.button(19, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.button(
                21,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.button(
                23,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.button(25, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        menu.open(player);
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
                        var _ =
                                kit.tasks()
                                        .later(
                                                3,
                                                menu.ifOpen(player, () -> flagsMenu(player, own)));
                    });
            slot += 2;
        }
        menu.button(22, icon(Material.ARROW, "back"), e -> hub(player));
        menu.open(player);
    }

    /** A random public plot other than the player's own. */
    void randomVisit(Player player) {
        LocalDate week = kit.api().time().gameDay().minusDays(7);
        var _ =
                kit.api()
                        .database()
                        .async(
                                c ->
                                        ProfileRepository.browse(
                                                c, ProfileRepository.Sort.NEW, BROWSE_LIMIT, week))
                        .thenAcceptAsync(
                                rows -> {
                                    List<ProfileRepository.BrowseRow> others =
                                            new ArrayList<>(rows);
                                    others.removeIf(r -> r.owner().equals(player.getUniqueId()));
                                    if (others.isEmpty()) {
                                        kit.send(player, "world.housing.random_none");
                                        return;
                                    }
                                    var pick =
                                            others.get(
                                                    java.util.concurrent.ThreadLocalRandom.current()
                                                            .nextInt(others.size()));
                                    var _ = housing.visit(player, pick.owner(), false);
                                },
                                kit.tasks().main());
    }

    private List<Player> visitors(PlotState s) {
        List<Player> out = new ArrayList<>();
        for (Player p : presence.playersIn(s.info.plotId())) {
            if (!p.getUniqueId().equals(s.info.owner())) {
                out.add(p);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ browser

    /** /부두 둘러보기: public plots, best first. */
    void browse(Player player, ProfileRepository.Sort sort, int page) {
        var _ =
                kit.api()
                        .database()
                        .async(
                                c ->
                                        ProfileRepository.browse(
                                                c,
                                                sort,
                                                BROWSE_LIMIT,
                                                kit.api().time().gameDay().minusDays(7)))
                        .thenAcceptAsync(
                                rows -> showBrowse(player, sort, rows, page), kit.tasks().main());
    }

    private void showBrowse(
            Player player,
            ProfileRepository.Sort sort,
            List<ProfileRepository.BrowseRow> rows,
            int page) {
        if (!player.isOnline()) {
            return;
        }
        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        t(
                                "browse_title",
                                Placeholder.component("sort", t("sort." + sort.key())),
                                Placeholder.unparsed("page", String.valueOf(pg + 1)),
                                Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < rows.size(); i++) {
            ProfileRepository.BrowseRow r = rows.get(pg * PER_PAGE + i);
            int rank = pg * PER_PAGE + i + 1;
            String name =
                    r.name().isEmpty()
                            ? plain(
                                    kit.api()
                                            .messages()
                                            .get(
                                                    "world.housing.default_name",
                                                    Placeholder.unparsed("owner", r.ownerName())))
                            : r.name();
            List<Component> lore = new ArrayList<>();
            lore.add(t("plot.owner", Placeholder.unparsed("owner", r.ownerName())));
            lore.add(
                    t(
                            "plot.stats",
                            Placeholder.unparsed("likes", String.valueOf(r.likes())),
                            Placeholder.unparsed("visits", String.valueOf(r.visits())),
                            Placeholder.unparsed("size", String.valueOf(r.size()))));
            if (!r.greeting().isEmpty()) {
                lore.add(t("plot.greeting", Placeholder.unparsed("greeting", r.greeting())));
            }
            lore.add(Component.empty());
            lore.add(t("plot.click"));
            ItemStack stack =
                    head(
                            Icons.of(
                                    Material.PLAYER_HEAD,
                                    t(
                                            "plot.name",
                                            Placeholder.unparsed("rank", String.valueOf(rank)),
                                            Placeholder.unparsed("name", name)),
                                    lore),
                            r.owner());
            UUID owner = r.owner();
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, rows.size() - pg * PER_PAGE, 1, 4, COLUMNS),
                    stack,
                    e -> {
                        player.closeInventory();
                        var _ = housing.visit(player, owner, false);
                    });
        }
        if (rows.isEmpty()) {
            menu.button(22, icon(Material.MAP, "empty"), null);
        }
        menu.button(
                49,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        if (pg > 0) {
            menu.button(45, arrow("previous"), e -> showBrowse(player, sort, rows, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> showBrowse(player, sort, rows, pg + 1));
        }
        // Top row: sort tabs
        ProfileRepository.Sort[] sorts = ProfileRepository.Sort.values();
        for (int i = 0; i < sorts.length && i < SORT_SLOTS.length; i++) {
            ProfileRepository.Sort s = sorts[i];
            boolean selected = s == sort;
            Component name = t("sort." + s.key());
            ItemStack tab =
                    Icons.of(
                            selected ? Material.LIME_DYE : Material.GRAY_DYE,
                            selected
                                    ? t("sort_selected", Placeholder.component("name", name))
                                    : name,
                            lore(selected ? "sort_on" : "sort_off"));
            if (selected) {
                tab.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            menu.button(SORT_SLOTS[i], tab, e -> browse(player, s, 0));
        }
        menu.open(player);
    }

    private static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(c);
    }

    // ------------------------------------------------------------------ builders and bans

    /** Co-builder list (bans=false) or ban list (bans=true) of my plot. */
    void people(Player player, PlotState own, boolean bans, int page) {
        var uuids = bans ? own.profile.banned() : own.info.members();
        var _ =
                kit.api()
                        .database()
                        .async(c -> ProfileRepository.names(c, uuids))
                        .thenAcceptAsync(
                                names -> showPeople(player, own, bans, names, page),
                                kit.tasks().main());
    }

    private void showPeople(
            Player player, PlotState own, boolean bans, List<String[]> names, int page) {
        if (!player.isOnline()) {
            return;
        }
        String kind = bans ? "bans" : "builders";
        int pages = Math.max(1, (names.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu = new Menu(t(kind + "_title", pageTags(pg, pages)), 6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < names.size(); i++) {
            String[] n = names.get(pg * PER_PAGE + i);
            UUID uuid = UUID.fromString(n[0]);
            String name = n[1];
            ItemStack stack =
                    head(
                            Icons.of(
                                    Material.PLAYER_HEAD,
                                    t("person", Placeholder.unparsed("name", name)),
                                    lore(kind + "_remove")),
                            uuid);
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, names.size() - pg * PER_PAGE, 1, 4, COLUMNS),
                    stack,
                    e -> {
                        if (bans) {
                            settings.banUuid(player, own, own.info.plotId(), uuid, name, false);
                        } else {
                            var _ = actions.applyMember(own, uuid, false);
                            kit.send(
                                    player,
                                    "world.housing.member_removed",
                                    Placeholder.unparsed("name", name));
                        }
                        var _ =
                                kit.tasks()
                                        .later(
                                                5,
                                                menu.ifOpen(
                                                        player,
                                                        () -> people(player, own, bans, pg)));
                    });
        }
        if (names.isEmpty()) {
            menu.button(22, icon(Material.MAP, kind + "_empty"), null);
        }
        menu.button(47, icon(Material.ARROW, "back"), e -> hub(player));
        if (pg > 0) {
            menu.button(45, arrow("previous"), e -> showPeople(player, own, bans, names, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> showPeople(player, own, bans, names, pg + 1));
        }
        menu.button(
                51,
                icon(bans ? Material.IRON_BARS : Material.WRITABLE_BOOK, kind + "_add"),
                e -> {
                    player.closeInventory();
                    askName(
                            player,
                            kind,
                            name -> {
                                if (bans) {
                                    settings.ban(player, name, true);
                                } else {
                                    actions.member(player, name, true);
                                }
                            });
                });
        menu.open(player);
    }

    private void askName(Player player, String kind, Consumer<String> result) {
        var msg = kit.api().messages();
        kit.api()
                .dialogs()
                .input(
                        player,
                        t(kind + "_add.name"),
                        List.of(t(kind + "_add.lore")),
                        msg.get("world.housing.ask_player"),
                        "",
                        16,
                        false,
                        msg.get("world.housing.ask_confirm"),
                        msg.get("world.housing.ask_cancel"),
                        name -> {
                            String n = name.strip();
                            if (n.matches("[A-Za-z0-9_]{2,16}")) {
                                result.accept(n);
                            } else {
                                kit.send(player, "world.housing.bad_name");
                            }
                        });
    }

    // ------------------------------------------------------------------ visitors

    private void visitorsMenu(Player player, PlotState own, int page) {
        List<Player> list = visitors(own);
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu = new Menu(t("visitors_title", pageTags(pg, pages)), 6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < list.size(); i++) {
            Player v = list.get(pg * PER_PAGE + i);
            boolean member = own.info.isMember(v.getUniqueId());
            // A co-builder cannot be added again: the right click kicks like a plain click
            List<Component> lines = new ArrayList<>();
            if (member) {
                lines.add(t("visitor_member"));
                lines.add(Component.empty());
            }
            lines.add(t("hint.kick"));
            if (!member) {
                lines.add(t("hint.add_builder"));
            }
            lines.add(t("hint.ban"));
            ItemStack stack =
                    head(
                            Icons.of(
                                    Material.PLAYER_HEAD,
                                    t("person", Placeholder.unparsed("name", v.getName())),
                                    lines),
                            v.getUniqueId());
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, list.size() - pg * PER_PAGE, 1, 4, COLUMNS),
                    stack,
                    e -> {
                        if (e.getClick() == ClickType.SHIFT_LEFT
                                || e.getClick() == ClickType.SHIFT_RIGHT) {
                            settings.banUuid(
                                    player,
                                    own,
                                    own.info.plotId(),
                                    v.getUniqueId(),
                                    v.getName(),
                                    true);
                        } else if (e.getClick() == ClickType.RIGHT && !member) {
                            var _ = actions.applyMember(own, v.getUniqueId(), true);
                            kit.send(
                                    player,
                                    "world.housing.member_added",
                                    Placeholder.unparsed("name", v.getName()));
                        } else {
                            settings.kick(player, v.getName());
                        }
                        var _ =
                                kit.tasks()
                                        .later(
                                                5,
                                                menu.ifOpen(
                                                        player,
                                                        () -> visitorsMenu(player, own, pg)));
                    });
        }
        if (list.isEmpty()) {
            menu.button(22, Icons.of(Material.MAP, t("visitors_empty.name"), List.of()), null);
        }
        if (pg > 0) {
            menu.button(45, arrow("previous"), e -> visitorsMenu(player, own, pg - 1));
        }
        menu.button(49, icon(Material.ARROW, "back"), e -> hub(player));
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> visitorsMenu(player, own, pg + 1));
        }
        menu.open(player);
    }
}
