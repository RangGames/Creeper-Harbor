package wiki.creeper.harbor.shop.ui;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.BundleDef;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.pearl.OrderReturns;
import wiki.creeper.harbor.shop.pearl.OrderReturns.Options;
import wiki.creeper.harbor.shop.pearl.OrderReturns.Page;
import wiki.creeper.harbor.shop.pearl.OrderReturns.Receipt;
import wiki.creeper.harbor.shop.pearl.PearlManager;

/** Only the server-side order ID crosses the confirmation boundary. */
public final class ReturnMenu {
    private final ShopRuntime rt;
    private final PearlManager pearls;
    private final MenuSupport ui;
    private final CosmeticManager cosmetics;
    private final ShopMenus shop;
    private static final String PREFIX = "shop.returns.";

    ReturnMenu(
            ShopRuntime rt,
            PearlManager pearls,
            MenuSupport ui,
            CosmeticManager cosmetics,
            ShopMenus shop) {
        this.rt = rt;
        this.pearls = pearls;
        this.ui = ui;
        this.cosmetics = cosmetics;
        this.shop = shop;
    }

    private Component text(String key) {
        return rt.api().messages().get(PREFIX + key);
    }

    private Component number(String key, long n) {
        return rt.api()
                .messages()
                .get(PREFIX + key, Placeholder.unparsed("count", Long.toString(n)));
    }

    private void error(Player player, Throwable ex) {
        rt.log().warn("Shop return operation failed", ex);
        if (player.isOnline()) player.sendMessage(text("failed"));
    }

    public static void remind(ShopRuntime rt, Player player) {
        UUID id = player.getUniqueId();
        var _ =
                rt.db(c -> OrderReturns.list(c, id))
                        .whenCompleteAsync(
                                (page, err) -> {
                                    if (err != null) {
                                        rt.log().warn("Return reminder lookup failed", err);
                                        return;
                                    }
                                    if (page == null || !page.options().alerts()) return;
                                    var deadline = Instant.now().plus(Duration.ofDays(1));
                                    long count =
                                            page.items().stream()
                                                    .filter(r -> r.expires().isBefore(deadline))
                                                    .count();
                                    if (count > 0 && player.isOnline())
                                        rt.api()
                                                .messages()
                                                .send(
                                                        player,
                                                        PREFIX + "remind",
                                                        Placeholder.unparsed(
                                                                "count", String.valueOf(count)));
                                },
                                rt.tasks().main());
    }

    void button(Player player, Menu menu) {
        UUID id = player.getUniqueId();
        menu.button(
                PearlShopMenu.RETURNS_SLOT,
                MenuSupport.named(Material.WRITABLE_BOOK, text("button")),
                e -> open(player, 0));
        var _ =
                rt.db(c -> OrderReturns.list(c, id))
                        .whenCompleteAsync(
                                (page, err) -> {
                                    if (err != null) {
                                        rt.log().warn("Return count failed", err);
                                        return;
                                    }
                                    if (page != null && menu.showing(player))
                                        menu.button(
                                                PearlShopMenu.RETURNS_SLOT,
                                                MenuSupport.icon(
                                                        "minecraft:writable_book",
                                                        null,
                                                        text("button"),
                                                        List.of(
                                                                number(
                                                                        "count",
                                                                        page.items().size()),
                                                                text("hint"))),
                                                e -> open(player, 0));
                                },
                                rt.tasks().main());
    }

    void open(Player player, int index) {
        if (!player.isOnline()) return;
        UUID id = player.getUniqueId();
        var loading = new Menu(text("button"), 6);
        loading.button(22, MenuSupport.named(Material.CLOCK, text("loading")), null);
        loading.open(player);
        var _ =
                rt.db(c -> OrderReturns.list(c, id))
                        .whenCompleteAsync(
                                (page, err) -> {
                                    if (!loading.showing(player)) return;
                                    if (err != null) {
                                        error(player, err);
                                        player.closeInventory();
                                        return;
                                    }
                                    if (page != null) draw(player, page, index);
                                },
                                rt.tasks().main());
    }

    private String name(Receipt r) {
        var key = HarborId.parse(r.target());
        return rt.cosmetic(key)
                .map(d -> d.name())
                .or(() -> rt.snapshot().get(BundleDef.TYPE, key).map(BundleDef::name))
                .orElseGet(() -> ContentNames.plain(key));
    }

    private ItemStack icon(Receipt r) {
        var key = HarborId.parse(r.target());
        long mins =
                Math.max(1, (Duration.between(Instant.now(), r.expires()).toSeconds() + 59) / 60);
        var left =
                rt.api()
                        .messages()
                        .get(
                                PREFIX + "left",
                                Placeholder.unparsed("days", "" + mins / 1440),
                                Placeholder.unparsed("hours", "" + (mins / 60 % 24)),
                                Placeholder.unparsed("minutes", "" + mins % 60));
        var lore = List.of(number("price", r.price()), left);
        var def = rt.cosmetic(key);
        return def.isPresent()
                ? ui.cosmeticIcon(def.get(), lore, List.of(text("click")))
                : MenuSupport.icon(
                        "minecraft:bundle",
                        null,
                        Component.text(name(r)),
                        List.of(lore.getFirst(), left, text("click")));
    }

    private void draw(Player p, Page page, int requested) {
        var data = page.items();
        int last = Math.max(0, (data.size() - 1) / 45);
        int at = Math.clamp(requested, 0, last);
        var m =
                new Menu(
                        rt.api()
                                .messages()
                                .get(
                                        PREFIX + "title",
                                        Placeholder.unparsed("count", "" + data.size()),
                                        Placeholder.unparsed("page", "" + (at + 1)),
                                        Placeholder.unparsed("pages", "" + (last + 1))),
                        6);
        if (data.isEmpty())
            m.button(
                    22,
                    MenuSupport.icon(
                            "minecraft:paper",
                            null,
                            text("empty"),
                            List.of(text("rule"), text("excluded"))),
                    null);
        for (int i = at * 45; i < Math.min(data.size(), at * 45 + 45); i++) {
            Receipt r = data.get(i);
            m.button(i % 45, icon(r), e -> m.afterClick(p, () -> confirm(p, r, at)));
        }
        if (at > 0)
            m.button(
                    45,
                    MenuSupport.named(
                            Material.ARROW, rt.api().messages().get("shop.menu.previous")),
                    e -> open(p, at - 1));
        if (at < last)
            m.button(
                    53,
                    MenuSupport.named(Material.ARROW, rt.api().messages().get("shop.menu.next")),
                    e -> open(p, at + 1));
        m.button(
                46,
                MenuSupport.named(Material.BOOK, text("back")),
                e -> shop.openShop(p, ShopMenus.Tab.ROTATION));
        Options opt = page.options();
        m.button(
                49,
                MenuSupport.named(Material.CLOCK, text(opt.newest() ? "newest" : "expiring")),
                e -> save(p, new Options(!opt.newest(), opt.alerts())));
        m.button(
                51,
                MenuSupport.icon(
                        "minecraft:comparator",
                        null,
                        text("options"),
                        List.of(text(opt.alerts() ? "on" : "off"), text("toggle"))),
                e -> save(p, new Options(opt.newest(), !opt.alerts())));
        m.button(
                52,
                MenuSupport.named(
                        Material.HEART_OF_THE_SEA,
                        number("balance", rt.profile(p.getUniqueId()).wallet().total())),
                null);
        m.open(p);
    }

    private void save(Player p, Options opts) {
        UUID id = p.getUniqueId();
        var lock = new Menu(text("options"), 6);
        lock.open(p);
        var _ =
                rt.db(
                                c -> {
                                    OrderReturns.settings(c, id, opts);
                                    return true;
                                })
                        .whenCompleteAsync(
                                (ok, err) -> {
                                    if (!lock.showing(p)) return;
                                    if (err != null) {
                                        error(p, err);
                                        p.closeInventory();
                                        return;
                                    }
                                    open(p, 0);
                                },
                                rt.tasks().main());
    }

    private void confirm(Player p, Receipt r, int page) {
        long before = rt.profile(p.getUniqueId()).wallet().total();
        var msg = rt.api().messages();
        rt.api()
                .dialogs()
                .confirm(
                        p,
                        text("confirm"),
                        List.of(
                                msg.get(
                                        PREFIX + "summary",
                                        Placeholder.unparsed("name", name(r)),
                                        Placeholder.unparsed("count", "" + r.price())),
                                msg.get(
                                        PREFIX + "change",
                                        Placeholder.unparsed("before", "" + before),
                                        Placeholder.unparsed("after", "" + (before + r.price()))),
                                text("warning")),
                        text("yes"),
                        text("cancel"),
                        yes -> {
                            if (!p.isOnline()) return;
                            if (!yes) {
                                open(p, page);
                                return;
                            }
                            UUID id = p.getUniqueId();
                            var _ =
                                    pearls.transact(tx -> OrderReturns.withdraw(tx, id, r.order()))
                                            .whenCompleteAsync(
                                                    (out, err) -> {
                                                        if (err != null) {
                                                            error(p, err);
                                                            return;
                                                        }
                                                        if (out == null) return;
                                                        var rejected =
                                                                MenuSupport.errorKey(out.result());
                                                        if (rejected.isPresent()) {
                                                            if (p.isOnline()) {
                                                                msg.send(p, rejected.get());
                                                                open(p, page);
                                                            }
                                                            return;
                                                        }
                                                        rt.notifyPlayer(
                                                                id, "SHOP_RETURN", r.price());
                                                        var _ =
                                                                cosmetics
                                                                        .refresh(id)
                                                                        .whenCompleteAsync(
                                                                                (ignored,
                                                                                        problem) -> {
                                                                                    if (problem
                                                                                            != null)
                                                                                        rt.log()
                                                                                                .warn(
                                                                                                        "Ownership refresh after return failed",
                                                                                                        problem);
                                                                                    if (p
                                                                                            .isOnline()) {
                                                                                        p
                                                                                                .sendMessage(
                                                                                                        number(
                                                                                                                "done",
                                                                                                                r
                                                                                                                        .price()));
                                                                                        open(
                                                                                                p,
                                                                                                page);
                                                                                    }
                                                                                },
                                                                                rt.tasks().main());
                                                    },
                                                    rt.tasks().main());
                        });
    }
}
