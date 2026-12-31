package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.ledger.Gold;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.economy.content.EconomyBalance;

/**
 * Text of the in-world fish market price board (Text Display over market_board stations, docs 20
 * 7.4 step 6 "the fish market board (Text Display) is refreshed too"). Shows the species whose
 * market factor is furthest from 1.0 (balance.yml economy.market.board.display_lines, proposed)
 * with their ★1 price right now. Main thread.
 */
final class MarketBoardText {

    private MarketBoardText() {}

    static Component species(HarborApi api, FishDef fish) {
        String grade = fish.grade().key();
        Component label =
                Component.text("◆ ")
                        .append(api.messages().get("collection.grade." + grade))
                        .appendSpace()
                        .append(Component.text(fish.name()));
        return api.messages().get("item.name." + grade, Placeholder.component("name", label));
    }

    // The inventory uses item colors. The outdoor board needs its own high-contrast palette.
    static TextColor boardColor(Grade grade) {
        return TextColor.color(
                switch (grade) {
                    case COMMON -> 0xf3f4ff;
                    case UNCOMMON -> 0xb8eecc;
                    case RARE -> 0xa2ceff;
                    case EPIC -> 0xe0bcff;
                    case LEGENDARY -> 0xffe088;
                    case MYTHIC -> 0xffb5ca;
                });
    }

    record Row(Component name, Component price, Component factor) {
        static Component pad(Component cell, float width) {
            return Component.empty()
                    .append(cell)
                    .append(
                            Component.text(GlyphText.space(width - GlyphText.width(cell)))
                                    .font(GlyphText.SPACE_FONT));
        }

        Component render(float nameWidth, float priceWidth) {
            return pad(name, nameWidth).append(pad(price, priceWidth)).append(factor);
        }
    }

    static Component build(HarborApi api, MarketEngine market) {
        Balance balance = api.content().snapshot().single(Balance.TYPE);
        EconomyBalance eb = market.balance();
        int lines = balance.integer("economy.market.board.display_lines", 10);
        double flat = balance.number("economy.market.board.flat", 0.01);
        List<FishDef> fish = new ArrayList<>();
        for (FishDef f : api.content().snapshot().all(FishDef.TYPE).values()) {
            if (f.sellable() && !f.releaseOnly()) {
                fish.add(f);
            }
        }
        fish.sort(
                Comparator.comparingDouble(
                                (FishDef f) -> -Math.abs(market.coefficient(f.id()) - 1.0))
                        .thenComparingInt(FishDef::no));
        Component text = api.messages().get("economy.market.board.display.title");
        List<Row> rows = new ArrayList<>();
        rows.add(
                new Row(
                        Component.text("이름", TextColor.color(0x96f4ff)),
                        Component.text("시세 ", TextColor.color(0xffed8c))
                                .append(QualityStars.full(QualityStars.enabled(api)))
                                .append(Component.text("1")),
                        Component.text("배율", TextColor.color(0xe9efff))));
        for (int i = 0; i < Math.min(lines, fish.size()); i++) {
            FishDef f = fish.get(i);
            double coef = market.coefficient(f.id());
            long price =
                    MarketMath.unitCents(
                                    f,
                                    wiki.creeper.harbor.common.model.Quality.of(1),
                                    (f.sizeMin() + f.sizeMax()) / 2,
                                    coef,
                                    1.0,
                                    eb)
                            .orElseThrow();
            String dir = coef > 1.0 + flat ? "up" : coef < 1.0 - flat ? "down" : "flat";
            rows.add(
                    new Row(
                            Component.text("◆ ", boardColor(f.grade()))
                                    .append(
                                            api.messages()
                                                    .get("collection.grade." + f.grade().key()))
                                    .appendSpace()
                                    .append(Component.text(f.name())),
                            Component.text(Gold.price(price) + "G", TextColor.color(0xffed8c)),
                            Component.empty()
                                    .append(
                                            api.messages()
                                                    .get("economy.market.board.display." + dir))
                                    .append(
                                            Component.text(
                                                    String.format(Locale.ROOT, " ×%.2f", coef),
                                                    TextColor.color(0xe9efff)))));
        }
        float names = 104, prices = 55;
        for (Row row : rows) {
            names = Math.max(names, GlyphText.width(row.name()) + 8);
            prices = Math.max(prices, GlyphText.width(row.price()) + 8);
        }
        for (Row row : rows) text = text.appendNewline().append(row.render(names, prices));
        if (fish.isEmpty()) {
            text =
                    text.appendNewline()
                            .append(api.messages().get("economy.market.board.display.empty"));
        }
        return text.appendNewline()
                .append(
                        api.messages()
                                .get(
                                        "economy.market.board.display.footer",
                                        Placeholder.unparsed("action", "우클릭")));
    }
}
