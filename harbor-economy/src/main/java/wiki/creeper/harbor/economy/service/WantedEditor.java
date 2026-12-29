package wiki.creeper.harbor.economy.service;

import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.economy.content.AuctionRefs;

/** A daily anonymous notice has no price or escrow. The selected name comes from live content. */
record WantedEditor(HarborApi api, WantedBoard board, Player player, WantedBoard.View source) {
    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    static List<String> choices(ContentSnapshot snapshot, String query) {
        var names = new TreeSet<String>();
        for (FishDef fish : snapshot.all(FishDef.TYPE).values()) {
            if (!fish.releaseOnly()) names.add(fish.name());
        }
        var refs = snapshot.single(AuctionRefs.TYPE);
        for (ItemDef item : snapshot.all(ItemDef.TYPE).values()) {
            if (item.tradeable()
                    && item.type() == ItemDef.Type.MATERIAL
                    && AuctionMath.itemRef(item.sellPrice(), item.buyPrice(), refs.of(item.id()))
                            .isPresent()) names.add(item.name());
        }
        String term = normalize(query);
        return names.stream()
                .filter(name -> !name.isBlank() && name.length() <= 128)
                .filter(name -> term.isEmpty() || normalize(name).contains(term))
                .toList();
    }

    static OptionalInt quantity(String text) {
        String raw = text.strip();
        if (!raw.matches("[0-9]{1,2}")) return OptionalInt.empty();
        int value = Integer.parseInt(raw);
        return value >= 1 && value <= 64 ? OptionalInt.of(value) : OptionalInt.empty();
    }

    void start(int amount) {
        String search = source.market().search();
        items(search == null || search.length() > 128 ? "" : search, 0, amount);
    }

    private Component ui(String key, TagResolver... values) {
        return api.messages().get("auction_ui." + key, values);
    }

    private void items(String query, int pageIndex, int amount) {
        if (!board.editable(player, source)) return;
        var options = choices(api.content().snapshot(), query);
        var page = DialogPage.of(options, pageIndex, 8);
        var menu = new DialogMenu(api, player, AuctionDialogs.PERMISSION);
        Runnable back = () -> items(query, page.index(), amount);
        menu.add(
                ui("find"),
                () ->
                        input(
                                ui("find"),
                                List.of(ui("find_tip")),
                                api.messages().get("economy.auction.search_label"),
                                query,
                                128,
                                value -> items(value.strip(), 0, amount),
                                back));
        if (!query.isBlank())
            menu.add(
                    api.messages().get("economy.auction.clear_search_name"),
                    () -> items("", 0, amount));
        int columns = 2;
        for (String name : page.items()) {
            Component label = Component.text(name);
            if (GlyphText.width(label) > 130) columns = 1;
            menu.add(
                    label,
                    ui("choose_tip"),
                    () -> amount(name, amount, draft -> items(query, page.index(), draft), false));
        }
        page.navigation(menu, api.messages(), next -> items(query, next, amount));
        menu.add(ui("board"), () -> board.open(player, source));
        var heading = page.title(api.messages(), api.messages().get("harbor_trade.publish"));
        var body = new java.util.ArrayList<Component>();
        body.add(ui("choose"));
        if (!query.isBlank())
            body.add(
                    api.messages()
                            .get(
                                    "economy.auction.search_current",
                                    Placeholder.unparsed("search", query)));
        if (options.isEmpty()) body.add(ui("no_match"));
        menu.show(heading, body, columns);
    }

    private void input(
            Component title,
            List<Component> body,
            Component label,
            String initial,
            int limit,
            Consumer<String> result,
            Runnable back) {
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        title,
                        body,
                        label,
                        initial,
                        limit,
                        false,
                        api.messages().get("economy.auction.yes"),
                        api.messages().get("economy.auction.no"),
                        result,
                        back);
    }

    private void amount(String item, int initial, IntConsumer back, boolean retry) {
        if (!board.editable(player, source)) return;
        var body = new java.util.ArrayList<Component>();
        body.add(ui("picked", Placeholder.unparsed("name", item)));
        if (retry) body.add(ui("bad_count"));
        input(
                api.messages().get("harbor_trade.publish"),
                body,
                ui("count"),
                Integer.toString(initial),
                2,
                raw -> {
                    var value = quantity(raw);
                    if (value.isPresent()) confirm(item, value.getAsInt(), back);
                    else amount(item, initial, back, true);
                },
                () -> back.accept(initial));
    }

    private void confirm(String item, int amount, IntConsumer back) {
        if (!board.editable(player, source)) return;
        var menu = new DialogMenu(api, player, AuctionDialogs.PERMISSION);
        var day = api.time().gameDay();
        var summary =
                ui(
                        "summary",
                        Placeholder.unparsed("name", item),
                        Placeholder.unparsed("amount", Integer.toString(amount)));
        menu.add(
                ui("post"),
                () -> {
                    if (!board.editable(player, source)) return;
                    if (!day.equals(api.time().gameDay())) {
                        api.dialogs()
                                .afterRegistration()
                                .notice(
                                        player,
                                        api.messages().get("harbor_trade.wanted"),
                                        List.of(ui("new_day")),
                                        ui("review"),
                                        () -> confirm(item, amount, back));
                    } else if (!choices(api.content().snapshot(), "").contains(item)) {
                        api.dialogs()
                                .afterRegistration()
                                .notice(
                                        player,
                                        api.messages().get("harbor_trade.wanted"),
                                        List.of(api.messages().get("harbor_trade.invalid_item")),
                                        ui("edit_item"),
                                        () -> back.accept(amount));
                    } else board.publish(player, source, amount, item);
                });
        menu.add(ui("edit_count"), () -> amount(item, amount, back, false));
        menu.add(ui("edit_item"), () -> back.accept(amount));
        menu.add(ui("board"), () -> board.open(player, source));
        menu.show(
                api.messages().get("harbor_trade.publish"),
                List.of(summary, api.messages().get("harbor_trade.notice")),
                2);
    }
}
