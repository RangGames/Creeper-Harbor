package wiki.creeper.harbor.world.housing;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Owner-only visitor and access lists. */
final class DockPeople extends DockMenuBase {
    private final PlotActions actions;
    private final PlotSettings settings;
    private final PlotPresence presence;

    DockPeople(
            WorldKit kit,
            HousingManager housing,
            PlotActions actions,
            PlotSettings settings,
            PlotPresence presence) {
        super(kit, housing);
        this.actions = actions;
        this.settings = settings;
        this.presence = presence;
    }

    List<Player> visitors(PlotState s) {
        List<Player> out = new ArrayList<>();
        for (Player p : presence.playersIn(s.info.plotId())) {
            if (!p.getUniqueId().equals(s.info.owner())) {
                out.add(p);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ builders and bans

    private boolean available(Player player) {
        return player.isOnline()
                && !player.isDead()
                && player.hasPermission("harbor.world.housing")
                && !kit.api().players().frozen(player.getUniqueId());
    }

    private boolean owner(Player player, PlotState own) {
        return available(player)
                && own.info.owner().equals(player.getUniqueId())
                && housing.state(own.info.plotId()).orElse(null) == own;
    }

    /** The command manages the approved visitor list, not the people currently on the plot. */
    void open(Player player, boolean adding) {
        if (!available(player)) return;
        var current = kit.api().dialogs().reserve(player);
        var _ =
                housing.loadOwner(player.getUniqueId())
                        .whenCompleteAsync(
                                (found, error) -> {
                                    if (!current.getAsBoolean() || !available(player)) return;
                                    if (error != null) {
                                        kit.log().warn("Dock visitor lookup failed", error);
                                        kit.send(player, "world.housing.failed");
                                    } else if (found.isEmpty()) {
                                        kit.send(player, "world.housing.no_plot");
                                    } else if (adding) {
                                        askName(player, found.get(), false, 0, null);
                                    } else {
                                        people(player, found.get(), false, 0);
                                    }
                                },
                                kit.tasks().main());
    }

    /** Approved visitors (bans=false) or the ban list (bans=true) of my plot. */
    void people(Player player, PlotState own, boolean bans, int page) {
        if (!owner(player, own)) return;
        var current = kit.api().dialogs().reserve(player);
        var source = player.getOpenInventory().getTopInventory().getHolder(false);
        var uuids = bans ? own.profile.banned() : own.info.members();
        var _ =
                kit.api()
                        .database()
                        .async(c -> ProfileRepository.names(c, uuids))
                        .whenCompleteAsync(
                                (names, error) -> {
                                    if (!current.getAsBoolean() || !owner(player, own)) return;
                                    if (source instanceof Menu previous
                                            && !previous.showing(player)) return;
                                    if (error != null) {
                                        kit.log().warn("Dock visitor names lookup failed", error);
                                        kit.send(player, "world.housing.failed");
                                        return;
                                    }
                                    showPeople(player, own, bans, names, page);
                                },
                                kit.tasks().main());
    }

    private void showPeople(
            Player player, PlotState own, boolean bans, List<String[]> names, int page) {
        if (!owner(player, own)) return;
        String kind = bans ? "bans" : "builders";
        int pages = Math.max(1, (names.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(t(kind + "_title", pageTags(pg, pages)), 6)
                        .design(
                                bans
                                        ? wiki.creeper.harbor.core.gui.InventoryPage.BANS
                                        : wiki.creeper.harbor.core.gui.InventoryPage.BUILDERS);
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
                        if (!player.equals(e.getWhoClicked()) || !owner(player, own)) return;
                        var refresh = menu.ifOpen(player, () -> people(player, own, bans, pg));
                        if (bans) {
                            settings.banUuid(player, own, own.info.plotId(), uuid, name, false);
                            var _ = kit.tasks().later(5, refresh);
                            return;
                        }
                        if (!own.info.members().contains(uuid)) {
                            menu.afterClick(player, refresh);
                            return;
                        }
                        menu.clear(e.getRawSlot());
                        var _ =
                                actions.applyMember(own, uuid, false)
                                        .whenCompleteAsync(
                                                (_, error) -> {
                                                    if (!owner(player, own)) return;
                                                    if (error == null) {
                                                        kit.send(
                                                                player,
                                                                "world.housing.member_removed",
                                                                Placeholder.unparsed("name", name));
                                                    } else {
                                                        kit.log()
                                                                .warn(
                                                                        "Dock visitor removal failed",
                                                                        error);
                                                        kit.send(player, "world.housing.failed");
                                                    }
                                                    refresh.run();
                                                },
                                                kit.tasks().main());
                    });
        }
        if (names.isEmpty()) {
            menu.button(22, icon(Material.MAP, kind + "_empty"), null);
        }
        menu.button(
                47,
                icon(Material.ARROW, "back"),
                e ->
                        menu.afterClick(
                                player,
                                () -> {
                                    if (owner(player, own)) housing.openMenu(player);
                                }));
        if (pg > 0) {
            menu.button(
                    45,
                    arrow("previous"),
                    e ->
                            menu.afterClick(
                                    player, () -> showPeople(player, own, bans, names, pg - 1)));
        }
        if (pg < pages - 1) {
            menu.button(
                    53,
                    arrow("next"),
                    e ->
                            menu.afterClick(
                                    player, () -> showPeople(player, own, bans, names, pg + 1)));
        }
        menu.button(
                51,
                icon(bans ? Material.IRON_BARS : Material.WRITABLE_BOOK, kind + "_add"),
                e ->
                        menu.afterClick(
                                player,
                                () -> {
                                    if (!owner(player, own)) return;
                                    player.closeInventory();
                                    askName(player, own, bans, pg, null);
                                }));
        menu.guide(GuideTopic.DOCK).open(player);
    }

    static boolean validName(String name) {
        return name.matches("[A-Za-z0-9_]{1,16}");
    }

    private void askName(
            Player player, PlotState own, boolean bans, int page, @Nullable Component issue) {
        if (!owner(player, own)) return;
        var msg = kit.api().messages();
        String kind = bans ? "bans" : "builders";
        var body = new ArrayList<Component>();
        body.add(t(kind + "_add.lore"));
        if (issue != null) body.add(issue);
        Runnable back = () -> people(player, own, bans, page);
        kit.api()
                .dialogs()
                .afterRegistration()
                .input(
                        player,
                        t(kind + "_add.name"),
                        body,
                        msg.get("world.housing.ask_player"),
                        "",
                        16,
                        false,
                        msg.get("world.housing.ask_confirm"),
                        msg.get("world.housing.ask_cancel"),
                        name -> {
                            if (!owner(player, own)) return;
                            String n = name.strip();
                            if (!validName(n) || (bans && n.length() < 2)) {
                                askName(player, own, bans, page, msg.get("world.housing.bad_name"));
                            } else if (bans) {
                                settings.ban(player, n, true);
                            } else {
                                var current = kit.api().dialogs().reserve(player);
                                actions.member(
                                        player,
                                        n,
                                        true,
                                        found -> {
                                            if (!current.getAsBoolean()) return;
                                            if (found) back.run();
                                            else
                                                askName(
                                                        player,
                                                        own,
                                                        false,
                                                        page,
                                                        msg.get(
                                                                "world.housing.not_found",
                                                                Placeholder.unparsed("name", n)));
                                        });
                            }
                        },
                        back);
    }

    // ------------------------------------------------------------------ visitors

    void visitorsMenu(Player player, PlotState own, int page) {
        List<Player> list = visitors(own);
        int pages = Math.max(1, (list.size() + 4 - 1) / 4);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu = new Menu(t("visitors_title", pageTags(pg, pages)), 6);
        menu.band(0).band(5);
        for (int i = 0; i < 4 && pg * 4 + i < list.size(); i++) {
            Player v = list.get(pg * 4 + i);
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
                    9 + i * 9,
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
        menu.button(49, icon(Material.ARROW, "back"), e -> housing.openMenu(player));
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> visitorsMenu(player, own, pg + 1));
        }
        menu.guide(GuideTopic.VISITS).open(player);
    }
}
