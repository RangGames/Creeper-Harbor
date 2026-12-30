package wiki.creeper.harbor.shop.command;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings.NameChange;
import wiki.creeper.harbor.shop.order.ShopOrders;
import wiki.creeper.harbor.shop.util.UuidV7;

/** Never dispatch commands assembled from the recipient, search text, or display name. */
final class ShopPurchases extends ShopDialog {
    private final ShopOrders orders;

    ShopPurchases(ShopRuntime rt, ShopOrders orders) {
        super(rt);
        this.orders = orders;
    }

    boolean giftable(CosmeticDef item) {
        return rt.settings().features().gifting() && item.giftable() && orders.onSale(item);
    }

    private boolean gifts(Player p) {
        if (!available(p)) return false;
        if (rt.settings().features().gifting()) return true;
        p.sendMessage(shop("gift.disabled"));
        return false;
    }

    private boolean canReceive(PlayerRef target, CosmeticDef item) {
        return item.fishRequirement().isEmpty()
                || (Bukkit.getPlayer(target.uuid()) != null
                        && orders.meetsRequirement(target.uuid(), item));
    }

    void gift(Player p) {
        recipients(p, 0);
    }

    private void recipients(Player p, int requested) {
        if (!gifts(p)) return;
        var targets =
                Bukkit.getOnlinePlayers().stream()
                        .filter(peer -> !p.equals(peer) && peer.isOnline() && p.canSee(peer))
                        .map(peer -> new PlayerRef(peer.getUniqueId(), peer.getName()))
                        .sorted(
                                Comparator.comparing(
                                        PlayerRef::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        var menu = menu(p);
        var body = new ArrayList<Component>();
        body.add(msg(targets.isEmpty() ? "offline" : "recipients"));
        var page = Page.of(targets.size(), requested, 8);
        menu.add(msg("manual"), () -> enterRecipient(p, page.number(), null));
        menu.add(msg("refresh"), () -> recipients(p, page.number()));
        for (var target : targets.subList(page.first(), page.end())) {
            menu.add(Component.text(target.name()), () -> catalog(p, target, "", 0, null));
        }
        navigate(menu, body, page, n -> recipients(p, n));
        menu.guide(GuideTopic.GIFT).show(msg("recipient"), body, 2);
    }

    private void enterRecipient(Player p, int page, @Nullable Component error) {
        if (!gifts(p)) return;
        var body = new ArrayList<Component>();
        if (error != null) body.add(error);
        body.add(msg("offline"));
        rt.api()
                .dialogs()
                .afterRegistration()
                .input(
                        p,
                        msg("recipient"),
                        body,
                        msg("account"),
                        "",
                        16,
                        false,
                        msg("find"),
                        msg("back"),
                        name -> resolve(p, name, null, page),
                        () -> recipients(p, page));
    }

    void gift(Player p, String name, @Nullable String raw) {
        resolve(p, name, raw, 0);
    }

    private void resolve(Player p, String name, @Nullable String raw, int page) {
        if (!gifts(p)) return;
        if (name.isBlank()) {
            enterRecipient(p, page, shop("gift.unknown"));
            return;
        }
        read(
                p,
                rt.api().players().find(name),
                result -> {
                    if (!gifts(p)) return;
                    if (result.isEmpty() || result.get().uuid().equals(p.getUniqueId())) {
                        enterRecipient(
                                p, page, shop(result.isEmpty() ? "gift.unknown" : "gift.self"));
                        return;
                    }
                    PlayerRef target = result.get();
                    if (raw == null) {
                        catalog(p, target, "", 0, null);
                        return;
                    }
                    var item = GiftNames.resolve(rt.snapshot().all(CosmeticDef.TYPE), raw);
                    if (item.isEmpty()) catalog(p, target, "", 0, shop("error.unknown_cosmetic"));
                    else review(p, target, item.get(), "", 0);
                });
    }

    private Component recipient(PlayerRef target) {
        return msg("to", value("target", target.name()));
    }

    private Component product(CosmeticDef def) {
        return msg("product", value("name", def.name()), value("price", def.price()));
    }

    private void catalog(
            Player p, PlayerRef target, String query, int requested, @Nullable Component notice) {
        if (!gifts(p)) return;
        var products =
                GiftNames.catalog(
                        rt.snapshot().all(CosmeticDef.TYPE).values(),
                        query,
                        item -> giftable(item) && canReceive(target, item));
        var page = Page.of(products.size(), requested, 6);
        var menu = menu(p);
        var body = new ArrayList<Component>();
        if (notice != null) body.add(notice);
        body.add(recipient(target));
        if (!query.isEmpty()) body.add(msg("results", value("query", query)));
        if (products.isEmpty()) body.add(msg(query.isEmpty() ? "none" : "no_matches"));
        else body.add(msg("select"));
        for (var def : products.subList(page.first(), page.end())) {
            var label = product(def);
            var tip =
                    def.lore().isEmpty()
                            ? label
                            : label.appendNewline()
                                    .append(Component.text(String.join("\n", def.lore())));
            menu.add(label, tip, () -> review(p, target, def, query, page.number()));
        }
        navigate(menu, body, page, n -> catalog(p, target, query, n, null));
        menu.add(msg("search"), () -> search(p, target, query, page.number()));
        if (!query.isEmpty()) menu.add(msg("all"), () -> catalog(p, target, "", 0, null));
        else menu.add(msg("refresh"), () -> catalog(p, target, "", page.number(), null));
        menu.add(msg("change"), () -> gift(p));
        menu.guide(GuideTopic.GIFT).show(shop("gift.title"), body, 2);
    }

    private void search(Player p, PlayerRef target, String query, int page) {
        if (!gifts(p)) return;
        rt.api()
                .dialogs()
                .afterRegistration()
                .input(
                        p,
                        msg("search"),
                        List.of(recipient(target), msg("search_hint")),
                        msg("keyword"),
                        query,
                        48,
                        false,
                        msg("find"),
                        msg("back"),
                        text -> catalog(p, target, text, 0, null),
                        () -> catalog(p, target, query, page, null));
    }

    /** Freeze the displayed product and price and allocate exactly one order per confirmation. */
    record Gift(PlayerRef target, CosmeticDef item, UUID orderId) {
        boolean sameRecipient(Optional<PlayerRef> resolved) {
            return resolved.filter(
                            other ->
                                    target.uuid().equals(other.uuid())
                                            && target.name().equalsIgnoreCase(other.name()))
                    .isPresent();
        }

        boolean current(Optional<CosmeticDef> listing, Predicate<CosmeticDef> eligible) {
            return listing.filter(item::equals).filter(eligible).isPresent();
        }
    }

    private void review(Player p, PlayerRef target, CosmeticDef item, String query, int page) {
        if (!gifts(p)) return;
        var quote = new Gift(target, item, UuidV7.next());
        if (!quote.current(rt.cosmetic(item.id()), this::giftable)) {
            catalog(p, target, query, page, shop("gift.not_giftable"));
            return;
        }
        if (!canReceive(target, item)) {
            catalog(p, target, query, page, shop("gift.requirement"));
            return;
        }
        menu(p).guide(GuideTopic.GIFT)
                .add(msg("send", value("price", item.price())), () -> buy(p, quote, query, page))
                .add(shop("confirm.no"), () -> catalog(p, target, query, page, null))
                .show(
                        shop("gift.title"),
                        List.of(
                                recipient(target),
                                product(item),
                                shop("confirm.order"),
                                shop("confirm.no_refund")),
                        2);
    }

    private void buy(Player p, Gift quote, String query, int page) {
        if (!gifts(p)) return;
        var target = quote.target();
        read(
                p,
                rt.api().players().find(target.name()),
                resolved -> {
                    if (!gifts(p)) return;
                    if (!quote.sameRecipient(resolved) || target.uuid().equals(p.getUniqueId())) {
                        enterRecipient(p, 0, msg("recipient_changed"));
                        return;
                    }
                    if (!quote.current(rt.cosmetic(quote.item().id()), this::giftable)) {
                        catalog(p, target, query, page, msg("price_changed"));
                        return;
                    }
                    receipt(
                            p,
                            orders.gift(
                                    p, target.name(), quote.item(), quote.orderId(), target.uuid()),
                            msg(
                                    "sent",
                                    value("target", target.name()),
                                    value("name", quote.item().name()),
                                    value("price", quote.item().price())),
                            () -> catalog(p, target, query, page, null));
                });
    }

    private boolean names(Player p) {
        if (!available(p)) return false;
        if (rt.settings().features().nameChange()) return true;
        p.sendMessage(shop("name.disabled"));
        return false;
    }

    void changeName(Player p) {
        enterName(p, "", null);
    }

    private void enterName(Player p, String initial, @Nullable Component notice) {
        if (!names(p)) return;
        var rule = rt.settings().nameChange();
        var body = new ArrayList<Component>();
        if (notice != null) body.add(notice);
        body.add(
                shop(
                        "name.format",
                        value("min", rule.minLength()),
                        value("max", rule.maxLength())));
        body.add(msg("name_hint", value("price", rule.price())));
        rt.api()
                .dialogs()
                .afterRegistration()
                .onShown(() -> rt.api().guide(p, GuideTopic.NICKNAME))
                .input(
                        p,
                        shop("name.title"),
                        body,
                        msg("name"),
                        initial.length() <= rule.maxLength() ? initial : "",
                        rule.maxLength(),
                        false,
                        msg("preview"),
                        shop("confirm.no"),
                        input -> changeName(p, input));
    }

    record Name(String display, NameChange rule, UUID orderId) {
        boolean current(NameChange latest) {
            return rule.equals(latest) && ShopOrders.validName(display, latest);
        }
    }

    void changeName(Player p, String input) {
        if (!names(p)) return;
        String name = DisplayNameInput.parse(input);
        var rule = rt.settings().nameChange();
        if (!ShopOrders.validName(name, rule)) {
            enterName(p, "", shop("name.invalid"));
            return;
        }
        if (rt.bannedWords().blocks(name)) {
            enterName(p, "", shop("name.banned"));
            return;
        }
        var quote = new Name(name, rule, UuidV7.next());
        menu(p).guide(GuideTopic.NICKNAME)
                .add(msg("rename", value("price", rule.price())), () -> rename(p, quote))
                .add(msg("edit"), () -> enterName(p, name, null))
                .show(
                        shop("name.title"),
                        List.of(
                                shop(
                                        "name.body",
                                        value("name", name),
                                        value("price", rule.price())),
                                msg("identity"),
                                shop("confirm.order"),
                                shop("confirm.no_refund")),
                        2);
    }

    private void rename(Player p, Name quote) {
        if (!names(p)) return;
        if (!quote.current(rt.settings().nameChange())) {
            enterName(p, quote.display(), msg("price_changed"));
            return;
        }
        if (rt.bannedWords().blocks(quote.display())) {
            enterName(p, "", shop("name.banned"));
            return;
        }
        int price = quote.rule().price();
        receipt(
                p,
                orders.changeName(p, quote.display(), quote.orderId(), price),
                msg("renamed", value("name", quote.display()), value("price", price)),
                () -> enterName(p, quote.display(), null));
    }

    private void receipt(
            Player p,
            CompletableFuture<Optional<String>> order,
            Component success,
            Runnable retry) {
        var current = rt.api().dialogs().reserve(p);
        var _ =
                order.whenCompleteAsync(
                        (result, error) -> {
                            if (error != null)
                                rt.log().warn("Could not complete shop order", error);
                            if (!p.isOnline()) return;
                            var key = error == null ? result : Optional.of("shop.error.failed");
                            Component feedback =
                                    key.map(k -> rt.api().messages().get(k)).orElse(success);
                            if (!current.getAsBoolean() || !available(p)) {
                                p.sendMessage(feedback);
                                return;
                            }
                            var menu = menu(p);
                            if (key.isPresent()) menu.add(msg("back"), retry);
                            menu.add(msg("pearls"), () -> p.performCommand("진주"));
                            menu.add(msg("shop"), () -> p.performCommand("상점"));
                            menu.show(msg("receipt"), List.of(feedback), 2);
                        },
                        rt.tasks().main());
    }
}
