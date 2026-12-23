package wiki.creeper.harbor.world.housing;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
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
        menu.button(47, icon(Material.ARROW, "back"), e -> housing.openMenu(player));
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

    void visitorsMenu(Player player, PlotState own, int page) {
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
        menu.button(49, icon(Material.ARROW, "back"), e -> housing.openMenu(player));
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> visitorsMenu(player, own, pg + 1));
        }
        menu.open(player);
    }
}
