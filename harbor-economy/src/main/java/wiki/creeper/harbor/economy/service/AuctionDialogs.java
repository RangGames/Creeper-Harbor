package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;

/** Entry checks for player-initiated auction screens. The settlement API has its own contract. */
final class AuctionDialogs {
    static final String PERMISSION = "harbor.economy.auction";
    static final long MAX_PRICE = 1_000_000_000L;

    private AuctionDialogs() {}

    static boolean available(HarborApi api, Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.hasPermission(PERMISSION)
                && !api.players().frozen(p.getUniqueId())
                && api.players().get(p.getUniqueId()).isPresent();
    }

    static BooleanSupplier reserve(HarborApi api, Player p) {
        var current = api.dialogs().reserve(p);
        var source = p.getOpenInventory().getTopInventory().getHolder(false);
        return () ->
                current.getAsBoolean()
                        && available(api, p)
                        && (!(source instanceof Menu previous) || previous.showing(p));
    }

    static void declined(
            HarborApi api,
            Player player,
            @Nullable Runnable back,
            String key,
            TagResolver... tags) {
        var msg = api.messages();
        if (back == null) {
            msg.send(player, key, tags);
            return;
        }
        api.dialogs()
                .afterRegistration()
                .notice(
                        player,
                        msg.get("economy.auction.list_title"),
                        List.of(msg.get(key, tags)),
                        msg.get("economy.auction.back"),
                        back);
    }

    static String gold(long amount) {
        return wiki.creeper.harbor.common.ledger.Gold.format(amount, 0);
    }

    /** Both the command's hard limit and the current stack's market bounds apply. */
    static OptionalLong parse(String raw, AuctionMath.Bounds bounds) {
        String value = raw.strip();
        if (value.matches("[0-9]{1,3}(,[0-9]{3}){1,3}")) value = value.replace(",", "");
        if (!value.matches("[0-9]{1,10}")) return OptionalLong.empty();
        long price = Long.parseLong(value);
        return price >= 1 && price <= MAX_PRICE && bounds.contains(price)
                ? OptionalLong.of(price)
                : OptionalLong.empty();
    }

    static void price(
            HarborApi api,
            Player p,
            String name,
            int count,
            AuctionMath.Bounds bounds,
            @Nullable String retry,
            LongConsumer accept,
            Runnable back) {
        if (!available(api, p)) return;
        var msg = api.messages();
        var dialogs = api.dialogs().afterRegistration();
        if (bounds.min() > MAX_PRICE) {
            declined(api, p, back, "auction_ui.too_large");
            return;
        }
        var body = new ArrayList<Component>();
        body.add(
                msg.get(
                        "auction_ui.stack",
                        Placeholder.unparsed("name", name),
                        Placeholder.unparsed("amount", Integer.toString(count))));
        body.add(
                msg.get(
                        "auction_ui.range",
                        Placeholder.unparsed("min", AuctionDialogs.gold(bounds.min())),
                        Placeholder.unparsed(
                                "max", AuctionDialogs.gold(Math.min(MAX_PRICE, bounds.max())))));
        if (retry != null) body.add(msg.get("auction_ui.invalid_price"));
        String initial = retry == null || retry.length() > 13 ? "" : retry;
        dialogs.input(
                p,
                msg.get("economy.auction.list_title"),
                body,
                msg.get("auction_ui.price"),
                initial,
                13,
                false,
                msg.get("auction_ui.preview"),
                msg.get("economy.auction.no"),
                text -> {
                    if (!available(api, p)) return;
                    var value = parse(text, bounds);
                    if (value.isPresent()) accept.accept(value.getAsLong());
                    else price(api, p, name, count, bounds, text, accept, back);
                },
                back);
    }
}
