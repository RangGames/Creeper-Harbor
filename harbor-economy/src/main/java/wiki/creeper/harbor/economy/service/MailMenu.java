package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * Mailbox screen (/우편함). The top row shows how many mails are waiting; the middle 4 rows hold 28
 * mails per page in 7 columns with a margin on both sides; the bottom row has previous · claim all
 * · next. The page is in the title. Clicking a mail claims just that one. Main thread only.
 */
final class MailMenu {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;

    private final MailManager mail;

    MailMenu(MailManager mail) {
        this.mail = mail;
    }

    void show(Player player, List<MailManager.Mail> mails) {
        show(player, mails, 0);
    }

    private void show(Player player, List<MailManager.Mail> mails, int page) {
        HarborApi api = mail.api();
        if (!player.isOnline()) {
            return;
        }
        if (mails.isEmpty()) {
            api.messages().send(player, "economy.mail.empty");
            player.closeInventory();
            return;
        }
        int pages = Math.max(1, (mails.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        api.messages()
                                .get(
                                        "economy.mail.title",
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.button(
                4,
                named(
                        Material.PAPER,
                        api.messages()
                                .get(
                                        "economy.mail.info",
                                        Placeholder.unparsed(
                                                "count", String.valueOf(mails.size()))),
                        List.of(
                                api.messages()
                                        .get(
                                                mail.isViewOnly()
                                                        ? "economy.mail.preview"
                                                        : "economy.mail.info_hint"))),
                null);
        int start = shown * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < mails.size(); i++) {
            MailManager.Mail m = mails.get(start + i);
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, mails.size() - start, 1, 4, COLUMNS),
                    icon(m),
                    mail.isViewOnly()
                            ? null
                            : e -> {
                                var _ = mail.claim(player, m, true, true);
                            });
        }
        if (shown > 0) {
            menu.button(
                    45,
                    named(Material.ARROW, api.messages().get("economy.mail.previous"), List.of()),
                    e -> show(player, mails, shown - 1));
        }
        long claimable = mails.stream().filter(m -> !m.held()).count();
        if (mail.isViewOnly()) {
            menu.button(
                    49,
                    named(
                            Material.CLOCK,
                            api.messages().get("economy.mail.refresh"),
                            List.of(api.messages().get("economy.mail.preview"))),
                    e -> mail.open(player));
        } else
            menu.button(
                    49,
                    named(
                            Material.CHEST_MINECART,
                            api.messages()
                                    .get(
                                            "economy.mail.claim_all",
                                            Placeholder.unparsed(
                                                    "count", String.valueOf(claimable))),
                            List.of(
                                    api.messages().get("economy.mail.claim_all_hint"),
                                    Component.empty(),
                                    api.messages().get("economy.mail.claim_all_click"))),
                    e -> {
                        player.closeInventory();
                        mail.claimAll(player);
                    });
        if (shown < pages - 1) {
            menu.button(
                    53,
                    named(Material.ARROW, api.messages().get("economy.mail.next"), List.of()),
                    e -> show(player, mails, shown + 1));
        }
        menu.open(player);
    }

    /** Screen icon of one mail. */
    private ItemStack icon(MailManager.Mail mail) {
        HarborApi api = this.mail.api();
        ItemStack item = mail.item();
        ItemStack icon;
        if (item != null) {
            icon = item.clone();
        } else {
            icon = ItemStack.of(Material.GOLD_NUGGET);
            icon.setData(
                    DataComponentTypes.ITEM_NAME,
                    api.messages()
                            .get(
                                    "economy.mail.gold",
                                    Placeholder.unparsed("gold", String.valueOf(mail.gold()))));
        }
        List<Component> lore =
                new ArrayList<>(
                        Optional.ofNullable(icon.getData(DataComponentTypes.LORE))
                                .map(ItemLore::lines)
                                .orElse(List.of()));
        if (!lore.isEmpty()) {
            lore.add(Component.empty());
        }
        String sourceKey = "economy.mail.source." + mail.source();
        lore.add(
                api.messages()
                        .get(
                                api.messages().has(sourceKey) ? sourceKey : "economy.mail.from",
                                Placeholder.unparsed("source", mail.source())));
        if (mail.held()) {
            Instant until = mail.holdUntil();
            lore.add(
                    until == null
                            ? api.messages().get("economy.mail.held_manual")
                            : api.messages()
                                    .get(
                                            "economy.mail.held_until",
                                            Placeholder.unparsed(
                                                    "time", AuctionHouse.formatTime(api, until))));
        } else {
            lore.add(Component.empty());
            lore.add(
                    api.messages()
                            .get(
                                    this.mail.isViewOnly()
                                            ? "economy.mail.preview_item"
                                            : "economy.mail.claim_hint"));
        }
        icon.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        lore.stream()
                                .map(
                                        c ->
                                                c.decorationIfAbsent(
                                                        TextDecoration.ITALIC,
                                                        TextDecoration.State.FALSE))
                                .toList()));
        return icon;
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
