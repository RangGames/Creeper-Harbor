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
 */
final class HousingMenu {

    private static final int PER_PAGE = 45;
    private static final int BROWSE_LIMIT = 270;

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

    private void frame(Menu menu, int rows) {
        ItemStack filler =
                wiki.creeper.harbor.core.gui.MenuIcons.filler(
                        Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        for (int i = 0; i < 9; i++) {
            menu.button(i, filler, null);
            menu.button((rows - 1) * 9 + i, filler, null);
        }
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
        frame(menu, 6);
        if (own == null) {
            menu.button(4, icon(Material.OAK_SAPLING, "none"), e -> close(player, housing::home));
            menu.button(22, icon(Material.OAK_SAPLING, "none"), e -> close(player, housing::home));
            menu.button(
                    24,
                    icon(Material.COMPASS, "browse"),
                    e -> browse(player, ProfileRepository.Sort.WEEK, 0));
            menu.open(player);
            return;
        }
        PlotProfile pr = own.profile;
        menu.button(4, infoIcon(own), null);
        // Row 1: travel and decor
        menu.button(10, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.button(
                11,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.button(
                12,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.button(13, icon(Material.CHEST, "palette"), e -> close(player, palette));
        menu.button(14, icon(Material.EMERALD, "shop"), e -> close(player, shop));
        menu.button(15, icon(Material.ENDER_PEARL, "spawn"), e -> close(player, housing::setSpawn));
        menu.button(16, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        // Row 2: how the plot looks
        menu.button(
                19,
                icon(
                        Material.NAME_TAG,
                        "name",
                        Placeholder.unparsed("name", presence.displayName(own))),
                e -> close(player, p -> settings.askText(p, true)));
        menu.button(
                20,
                icon(
                        Material.WRITABLE_BOOK,
                        "greeting",
                        Placeholder.unparsed(
                                "greeting", pr.greeting().isEmpty() ? "-" : pr.greeting())),
                e -> close(player, p -> settings.askText(p, false)));
        menu.button(
                21,
                icon(
                        Material.CLOCK,
                        "time",
                        Placeholder.component(
                                "value", msg.get("world.housing.time." + pr.time().key()))),
                e -> {
                    settings.setTime(
                            player, pr.time().cycle(e.getClick() == ClickType.RIGHT ? -1 : 1));
                    var _ = kit.tasks().later(3, () -> hub(player));
                });
        menu.button(
                22,
                icon(
                        Material.WATER_BUCKET,
                        "weather",
                        Placeholder.component(
                                "value", msg.get("world.housing.weather." + pr.weather().key()))),
                e -> {
                    settings.setWeather(player, pr.weather().cycle(1));
                    var _ = kit.tasks().later(3, () -> hub(player));
                });
        menu.button(
                23,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));
        int next = expansion.nextSize(own.info.size());
        menu.button(
                24,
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
        menu.button(25, icon(Material.FEATHER, "guestbook"), e -> close(player, guestbook::open));
        // Row 3: people
        menu.button(
                28,
                icon(
                        Material.OAK_FENCE_GATE,
                        "policy",
                        Placeholder.component(
                                "policy",
                                msg.get("world.housing.policy." + own.info.visitPolicy().key()))),
                e -> close(player, actions::settings));
        menu.button(29, icon(Material.LEVER, "flags"), e -> flagsMenu(player, own));
        menu.button(
                30,
                icon(
                        Material.BRICKS,
                        "builders",
                        Placeholder.unparsed("count", "" + own.info.members().size())),
                e -> people(player, own, false, 0));
        menu.button(
                31,
                icon(
                        Material.BARRIER,
                        "bans",
                        Placeholder.unparsed("count", "" + pr.banned().size())),
                e -> people(player, own, true, 0));
        menu.button(
                32,
                icon(
                        Material.SPYGLASS,
                        "visitors",
                        Placeholder.unparsed("count", "" + visitors(own).size())),
                e -> visitorsMenu(player, own));
        menu.open(player);
    }

    /** Menu inside someone else's plot: like, guestbook, info, border, leave. */
    private void visitorHub(Player player, PlotState here) {
        Menu menu =
                new Menu(
                        t("visit_title", Placeholder.unparsed("name", presence.displayName(here))),
                        3);
        menu.button(4, infoIcon(here), null);
        menu.button(10, icon(Material.PINK_TULIP, "like"), e -> close(player, actions::like));
        menu.button(11, icon(Material.FEATHER, "write"), e -> close(player, guestbook::ask));
        menu.button(12, icon(Material.BOOK, "read"), e -> close(player, guestbook::open));
        menu.button(
                13,
                icon(Material.GLOWSTONE_DUST, "border"),
                e -> close(player, presence::showBorder));
        menu.button(
                14,
                icon(Material.COMPASS, "browse"),
                e -> browse(player, ProfileRepository.Sort.WEEK, 0));
        menu.button(
                15,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        menu.button(16, icon(Material.OAK_DOOR, "home"), e -> close(player, housing::home));
        menu.button(22, icon(Material.IRON_DOOR, "leave"), e -> close(player, housing::leave));
        menu.open(player);
    }

    /** What visitors may use in my plot. */
    private void flagsMenu(Player player, PlotState own) {
        Menu menu = new Menu(t("flags_title"), 3);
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
                            List.of(t(on ? "flag_on" : "flag_off"), t("flag_tip." + key))),
                    e -> {
                        settings.toggleFlag(player, flag);
                        var _ = kit.tasks().later(3, () -> flagsMenu(player, own));
                    });
            slot += 2;
        }
        menu.button(18, icon(Material.ARROW, "back"), e -> hub(player));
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
                    i,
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
            menu.button(
                    45,
                    icon(Material.ARROW, "previous"),
                    e -> showBrowse(player, sort, rows, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(
                    53, icon(Material.ARROW, "next"), e -> showBrowse(player, sort, rows, pg + 1));
        }
        int slot = 46;
        for (ProfileRepository.Sort s : ProfileRepository.Sort.values()) {
            Material m = s == sort ? Material.LIME_DYE : Material.GRAY_DYE;
            menu.button(
                    slot,
                    Icons.of(m, t("sort." + s.key()), lore(s == sort ? "sort_on" : "sort_off")),
                    e -> browse(player, s, 0));
            slot += slot == 48 ? 2 : 1;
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
        Menu menu = new Menu(t(kind + "_title"), 6);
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
                    i,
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
                        var _ = kit.tasks().later(5, () -> people(player, own, bans, pg));
                    });
        }
        if (names.isEmpty()) {
            menu.button(22, icon(Material.MAP, kind + "_empty"), null);
        }
        menu.button(45, icon(Material.ARROW, "back"), e -> hub(player));
        if (pg > 0) {
            menu.button(
                    46,
                    icon(Material.ARROW, "previous"),
                    e -> showPeople(player, own, bans, names, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(
                    52,
                    icon(Material.ARROW, "next"),
                    e -> showPeople(player, own, bans, names, pg + 1));
        }
        menu.button(
                49,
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

    private void visitorsMenu(Player player, PlotState own) {
        List<Player> list = visitors(own);
        Menu menu = new Menu(t("visitors_title"), 6);
        for (int i = 0; i < PER_PAGE && i < list.size(); i++) {
            Player v = list.get(i);
            boolean member = own.info.isMember(v.getUniqueId());
            ItemStack stack =
                    head(
                            Icons.of(
                                    Material.PLAYER_HEAD,
                                    t("person", Placeholder.unparsed("name", v.getName())),
                                    lore(member ? "visitor_member" : "visitor_actions")),
                            v.getUniqueId());
            menu.button(
                    i,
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
                        var _ = kit.tasks().later(5, () -> visitorsMenu(player, own));
                    });
        }
        if (list.isEmpty()) {
            menu.button(22, icon(Material.MAP, "visitors_empty"), null);
        }
        menu.button(45, icon(Material.ARROW, "back"), e -> hub(player));
        menu.open(player);
    }
}
