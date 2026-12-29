package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.LedgerRecord;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * My transaction history (/거래내역, proposed). Reads recent ledger lines via Core
 * CurrencyService.history (newest first, up to 200 lines per currency). Reason names come from
 * messages_ko.yml {@code economy.history.reason.<reason>}, or the raw reason code if absent.
 * Read-only. Main thread only.
 *
 * <p>Layout: the top row has the currency tabs (gold · mulbineul; the selected one glints and is
 * marked "▶"); the middle 4 rows hold 28 lines in 7 columns with a margin on both sides; the bottom
 * row has previous · next. The page is in the title.
 */
final class LedgerHistoryMenu {

    private static final int LIMIT = 200;
    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;

    /** Currency tabs, around the middle of the top row. */
    private static final int GOLD_TAB = 3;

    private static final int MULBINEUL_TAB = 5;

    private final HarborApi api;
    private final Logger log;

    LedgerHistoryMenu(HarborApi api, Logger log) {
        this.api = api;
        this.log = log;
    }

    void open(Player player) {
        open(player, Currency.GOLD);
    }

    private void open(Player player, Currency currency) {
        var _ =
                api.currency()
                        .history(player.getUniqueId(), currency, LIMIT)
                        .thenAccept(rows -> show(player, currency, rows, 0))
                        .exceptionally(
                                e -> {
                                    log.warn("거래 내역을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
                                    return null;
                                });
    }

    private void show(Player player, Currency currency, List<LedgerRecord> rows, int page) {
        if (!player.isOnline()) {
            return;
        }
        String cur = currency.name().toLowerCase(Locale.ROOT);
        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        api.messages()
                                .get(
                                        "economy.history.title",
                                        Placeholder.component(
                                                "currency",
                                                api.messages()
                                                        .get("economy.history.currency." + cur)),
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.caption(1, cur);
        menu.caption(0, (shown + 1) + " / " + pages);
        menu.button(
                GOLD_TAB,
                tab(Currency.GOLD, currency == Currency.GOLD),
                currency == Currency.GOLD ? null : e -> open(player, Currency.GOLD));
        menu.button(
                MULBINEUL_TAB,
                tab(Currency.MULBINEUL, currency == Currency.MULBINEUL),
                currency == Currency.MULBINEUL ? null : e -> open(player, Currency.MULBINEUL));
        int start = shown * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < rows.size(); i++) {
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, rows.size() - start, 1, 4, COLUMNS),
                    icon(rows.get(start + i), cur),
                    null);
        }
        if (rows.isEmpty()) {
            menu.button(
                    22,
                    named(Material.PAPER, api.messages().get("economy.history.empty"), List.of()),
                    null);
        }
        if (shown > 0) {
            menu.button(
                    45,
                    named(
                            Material.ARROW,
                            api.messages().get("economy.history.previous"),
                            List.of()),
                    e -> show(player, currency, rows, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    53,
                    named(Material.ARROW, api.messages().get("economy.history.next"), List.of()),
                    e -> show(player, currency, rows, shown + 1));
        }
        menu.open(player);
    }

    /** A currency tab: the selected one glints and is marked "▶"; the other carries the hint. */
    private ItemStack tab(Currency currency, boolean selected) {
        ItemStack stack =
                named(
                        currency == Currency.GOLD
                                ? Material.GOLD_INGOT
                                : Material.PRISMARINE_CRYSTALS,
                        api.messages()
                                .get(
                                        selected
                                                ? "economy.history.tab_selected"
                                                : "economy.history.tab",
                                        Placeholder.component(
                                                "currency",
                                                api.messages()
                                                        .get(
                                                                "economy.history.currency."
                                                                        + currency.name()
                                                                                .toLowerCase(
                                                                                        Locale
                                                                                                .ROOT)))),
                        selected
                                ? List.of()
                                : List.of(api.messages().get("economy.history.tab_hint")));
        if (selected) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    private ItemStack icon(LedgerRecord r, String cur) {
        String reasonKey = "economy.history.reason." + r.reason().toLowerCase(Locale.ROOT);
        Component reason =
                api.messages().has(reasonKey)
                        ? api.messages().get(reasonKey)
                        : api.messages().get("economy.history.reason.other");
        TagResolver[] tags = {
            Placeholder.unparsed(
                    "amount", r.exactDelta().abs().stripTrailingZeros().toPlainString()),
            Placeholder.unparsed("balance", r.balanceText()),
            Placeholder.unparsed("time", AuctionHouse.formatTime(api, r.createdAt())),
            Placeholder.component("reason", reason),
            Placeholder.component("unit", api.messages().get("economy.history.unit." + cur))
        };
        return named(
                r.exactDelta().signum() >= 0 ? Material.LIME_DYE : Material.RED_DYE,
                api.messages()
                        .get(
                                r.exactDelta().signum() >= 0
                                        ? "economy.history.gain"
                                        : "economy.history.spend",
                                tags),
                List.of(
                        api.messages().get("economy.history.balance", tags),
                        api.messages().get("economy.history.time", tags)));
    }

    private static ItemStack named(Material material, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        if (!lore.isEmpty()) {
            stack.setData(
                    DataComponentTypes.LORE,
                    ItemLore.lore(
                            lore.stream()
                                    .map(
                                            c ->
                                                    c.decorationIfAbsent(
                                                            TextDecoration.ITALIC,
                                                            TextDecoration.State.FALSE))
                                    .toList()));
        }
        return stack;
    }
}
