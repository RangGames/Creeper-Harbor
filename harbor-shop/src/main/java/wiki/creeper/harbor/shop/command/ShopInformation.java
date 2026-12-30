package wiki.creeper.harbor.shop.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.FestivalDef;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.festival.FestivalManager;

/** Explicit ledger and festival lookups. Passive notices remain independent of these screens. */
final class ShopInformation extends ShopDialog {
    private final FestivalManager festivals;

    ShopInformation(ShopRuntime rt, FestivalManager festivals) {
        super(rt);
        this.festivals = festivals;
    }

    private record PearlInfo(
            ShopRepository.WalletView view, List<ShopRepository.LedgerLine> lines) {}

    void pearls(Player p) {
        if (!available(p)) return;
        var id = p.getUniqueId();
        read(
                p,
                rt.db(
                        c ->
                                new PearlInfo(
                                        ShopRepository.walletView(c, id),
                                        ShopRepository.recentLedger(c, id, 10))),
                info -> ledger(p, info, 0));
    }

    private void ledger(Player p, PearlInfo info, int requested) {
        var wallet = info.view().wallet();
        var menu = menu(p);
        var body = new ArrayList<Component>();
        body.add(
                shop(
                        "pearl.balance",
                        value("total", wallet.total()),
                        value("paid", wallet.paid()),
                        value("free", wallet.free()),
                        value("debt", wallet.debt())));
        body.add(
                shop(
                        "pearl.availability",
                        value("available", info.view().available()),
                        value("held", info.view().held())));
        body.add(shop("pearl.order_notice"));
        var page = Page.of(info.lines().size(), requested, 5);
        body.add(msg(info.lines().isEmpty() ? "no_ledger" : "ledger"));
        for (var line : info.lines().subList(page.first(), page.end())) {
            body.add(
                    shop(
                            "pearl.line",
                            value("delta", (line.delta() > 0 ? "+" : "") + line.delta()),
                            value("reason", reasonName(line.reason())),
                            value("date", line.at().atZone(rt.api().time().zone()).toLocalDate())));
        }
        navigate(menu, body, page, n -> ledger(p, info, n));
        menu.add(msg("refresh"), () -> pearls(p));
        menu.add(msg("shop"), () -> p.performCommand("상점"));
        menu.add(msg("returns"), () -> p.performCommand("청약철회"));
        if (rt.settings().features().gifting())
            menu.add(shop("gift.title"), () -> p.performCommand("선물"));
        menu.guide(GuideTopic.PEARLS).show(msg("pearls"), body, 2);
    }

    private String reasonName(String reason) {
        String key = "shop.reason." + reason.toLowerCase(Locale.ROOT);
        return rt.api().messages().has(key)
                ? PlainTextComponentSerializer.plainText().serialize(rt.api().messages().get(key))
                : rt.api().messages().plainText("economy.history.reason.other");
    }

    void festival(Player p) {
        festival(p, 0);
    }

    private void festival(Player p, int requested) {
        if (!available(p)) return;
        List<FestivalDef> events =
                rt.settings().features().festival() ? festivals.current() : List.of();
        if (events.isEmpty()) {
            p.sendMessage(shop("festival.closed"));
            return;
        }
        var page = Page.of(events.size(), requested, 1);
        var event = events.get(page.number());
        read(
                p,
                festivals.topContributors(event.id(), 10),
                rows -> {
                    if (!rt.settings().features().festival()
                            || !festivals.current().contains(event)) {
                        p.sendMessage(shop("festival.closed"));
                        return;
                    }
                    long total =
                            festivals
                                    .gauge(event.id())
                                    .map(FestivalManager.Gauge::totalKrw)
                                    .orElse(0L);
                    int percent = progress(total, event.goalKrw());
                    var menu = menu(p);
                    var body = new ArrayList<Component>();
                    body.add(
                            shop(
                                    "festival.gauge",
                                    value("name", event.name()),
                                    value("percent", percent)));
                    body.add(shop("festival.plaque"));
                    if (rows.isEmpty()) body.add(msg("no_supporters"));
                    for (String[] row : rows)
                        body.add(shop("festival.plaque_line", value("name", row[0])));
                    navigate(menu, body, page, n -> festival(p, n));
                    menu.add(msg("refresh"), () -> festival(p, page.number()));
                    menu.add(msg("shop"), () -> p.performCommand("상점"));
                    menu.guide(GuideTopic.FESTIVAL).show(msg("festival"), body, 2);
                });
    }

    static int progress(long total, long goal) {
        if (total <= 0) return 0;
        if (total >= Math.max(1, goal)) return 100;
        return (int) Math.min(99, 100.0 * total / goal);
    }
}
