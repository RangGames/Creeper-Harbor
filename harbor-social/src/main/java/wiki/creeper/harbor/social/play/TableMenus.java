package wiki.creeper.harbor.social.play;

import static wiki.creeper.harbor.social.Social.text;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialPage;
import wiki.creeper.harbor.social.play.SharedTable.Dish;
import wiki.creeper.harbor.social.play.SharedTable.Seat;

/** Only explicit interactions open a screen. Invitations sent to other diners stay passive. */
final class TableMenus {
    private final Social social;
    private final MessageService messages;
    private final Companions hub;
    private final SharedTable table;

    TableMenus(Social social, Companions hub, SharedTable table) {
        this.social = social;
        messages = social.api().messages();
        this.hub = hub;
        this.table = table;
    }

    private Component msg(String key, TagResolver... args) {
        return messages.get("shared_table." + key, args);
    }

    private DialogMenu menu(Player p) {
        return new DialogMenu(social.api(), p, "harbor.social");
    }

    private void back(DialogMenu menu, Player p) {
        menu.add(messages.get("companions.back"), () -> p.performCommand("동행 퀘스트"));
    }

    void notice(Player p, Component result) {
        if (!hub.access(p)) return;
        var menu = menu(p);
        if (table.available(p)) menu.add(msg("list"), () -> p.performCommand("동행 식탁"));
        back(menu, p);
        menu.show(msg("title"), List.of(result), 2);
    }

    void open(Player p, int requested) {
        if (!table.available(p)) {
            notice(p, msg("busy"));
            return;
        }
        long now = System.currentTimeMillis();
        var menu = menu(p);
        List<Component> body = new ArrayList<>();
        var own = table.current(p, now);
        var dish = table.preview(p);
        if (own != null) {
            body.add(
                    msg(
                            "mine",
                            text("dish", own.dish()),
                            text("count", own.remaining()),
                            text("seconds", own.seconds())));
            body.add(msg("keep"));
            menu.add(msg("end"), () -> p.performCommand("동행 식탁 닫기 " + own.ticket()));
        } else if (dish != null) {
            body.add(
                    msg("holding", text("dish", dish.def().name()), text("radius", dish.radius())));
            menu.add(msg("public_table"), () -> confirmOpen(p, dish, null));
            menu.add(msg("private_table"), () -> guests(p, dish, 0));
        } else body.add(msg("hint"));
        var visible = table.visible(p, now);
        var page = SocialPage.of(visible.size(), requested, 6);
        if (visible.isEmpty()) body.add(msg("none"));
        else body.add(msg("nearby"));
        for (var seat : visible.subList(page.first(), page.end())) {
            menu.add(
                    msg("owner", text("name", seat.name()), text("count", seat.remaining())),
                    msg(
                            "seat",
                            text("name", seat.name()),
                            text("dish", seat.dish()),
                            text("count", seat.remaining())),
                    () -> confirmMeal(p, seat, page.number()));
        }
        page.controls(menu, messages, body, n -> open(p, n));
        menu.add(messages.get("group.board.refresh"), () -> open(p, page.number()));
        back(menu, p);
        menu.show(msg("title"), body, 2);
    }

    void confirmMeal(Player guest, Seat seat, int page) {
        if (!table.available(guest)) return;
        var current =
                table.visible(guest, System.currentTimeMillis()).stream()
                        .filter(row -> row.ticket().equals(seat.ticket()))
                        .findFirst();
        if (current.isEmpty()) {
            notice(guest, msg("missing"));
            return;
        }
        var live = current.get();
        var body =
                msg(
                        "invite",
                        text("name", live.name()),
                        text("dish", live.dish()),
                        text("count", live.remaining()));
        menu(guest)
                .add(
                        msg("join"),
                        () -> guest.performCommand("동행 식탁 먹기 " + live.name() + " " + live.ticket()))
                .add(msg("list"), () -> open(guest, page))
                .show(msg("title"), List.of(body, msg("time", text("seconds", live.seconds()))), 2);
    }

    private record Guest(UUID id, String name) {}

    void offerTo(Player p, String name) {
        var dish = table.preview(p);
        if (dish == null) {
            notice(p, msg("invalid"));
            return;
        }
        var other = Bukkit.getPlayerExact(name);
        if (other == null || !table.mayInvite(p, other, dish.radius())) {
            notice(p, msg("unavailable", text("radius", dish.radius())));
            return;
        }
        confirmOpen(p, dish, new Guest(other.getUniqueId(), other.getName()));
    }

    private void guests(Player p, Dish dish, int requested) {
        if (!sameDish(p, dish)) return;
        var guests =
                Bukkit.getOnlinePlayers().stream()
                        .filter(other -> table.mayInvite(p, other, dish.radius()))
                        .map(other -> new Guest(other.getUniqueId(), other.getName()))
                        .sorted(Comparator.comparing(Guest::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        var menu = menu(p);
        var page = SocialPage.of(guests.size(), requested);
        List<Component> body = new ArrayList<>();
        body.add(
                msg(guests.isEmpty() ? "unavailable" : "guest_tip", text("radius", dish.radius())));
        for (var guest : guests.subList(page.first(), page.end())) {
            menu.add(Component.text(guest.name()), () -> confirmOpen(p, dish, guest));
        }
        page.controls(menu, messages, body, n -> guests(p, dish, n));
        menu.add(messages.get("group.board.refresh"), () -> guests(p, dish, page.number()));
        menu.add(msg("list"), () -> open(p, 0));
        menu.show(msg("private_table"), body, 2);
    }

    private boolean sameDish(Player p, Dish dish) {
        if (!table.available(p)) return false;
        if (dish.equals(table.preview(p))) return true;
        notice(p, msg("changed"));
        return false;
    }

    private void confirmOpen(Player p, Dish dish, @Nullable Guest guest) {
        if (!sameDish(p, dish)) return;
        Component description =
                guest == null
                        ? msg(
                                "share_all",
                                text("dish", dish.def().name()),
                                text("count", dish.portions()))
                        : msg(
                                "share_one",
                                text("dish", dish.def().name()),
                                text("name", guest.name()));
        menu(p).add(
                        msg("open"),
                        () -> {
                            if (!sameDish(p, dish)) return;
                            if (guest == null) p.performCommand("동행 식탁 열기");
                            else {
                                var found = Bukkit.getPlayerExact(guest.name());
                                if (found == null || !found.getUniqueId().equals(guest.id())) {
                                    notice(p, msg("unavailable", text("radius", dish.radius())));
                                    return;
                                }
                                p.performCommand("동행 식탁 열기 " + guest.name());
                            }
                        })
                .add(messages.get("group.cancel"), () -> open(p, 0))
                .show(
                        msg("title"),
                        List.of(
                                description,
                                msg("portion", text("seconds", dish.seconds())),
                                msg("keep")),
                        2);
    }
}
