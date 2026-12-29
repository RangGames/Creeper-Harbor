package wiki.creeper.harbor.shop.ui;

import static wiki.creeper.harbor.shop.ui.MenuSupport.named;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.chest.ChestManager;
import wiki.creeper.harbor.shop.content.ChestDef;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.util.UuidV7;

/**
 * The pearl chest screen (/보물함): published rates, pity, shard exchange and opening. The top row
 * shows the pity count and the shards; the middle 4 rows hold the contents with their rates in 7
 * columns with a margin on both sides (a click exchanges shards where the chest allows it); the
 * bottom row has the two open buttons in the middle, between the paging arrows when the contents
 * need more than one page. The page is in the title.
 */
final class ChestMenu {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;

    private final ShopRuntime rt;
    private final ChestManager chests;
    private final MenuSupport ui;

    ChestMenu(ShopRuntime rt, ChestManager chests, MenuSupport ui) {
        this.rt = rt;
        this.chests = chests;
        this.ui = ui;
    }

    void open(Player player) {
        if (!chests.enabled()) {
            ui.msg().send(player, "shop.chest.closed");
            return;
        }
        List<ChestDef> list = chests.available();
        if (list.isEmpty()) {
            ui.msg().send(player, "shop.chest.closed");
            return;
        }
        ChestDef chest = list.getFirst();
        var _ =
                chests.pity(player.getUniqueId(), chest)
                        .thenAccept(pity -> showChest(player, chest, pity, 0));
    }

    private void showChest(Player player, ChestDef chest, int pity, int page) {
        List<ChestDef.Entry> entries = chest.entries();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        ui.msg()
                                .get(
                                        "shop.chest.title",
                                        Placeholder.unparsed("name", chest.name()),
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.button(
                4,
                named(
                        Material.CLOCK,
                        ui.msg()
                                .get(
                                        "shop.chest.pity",
                                        Placeholder.unparsed("count", String.valueOf(pity)),
                                        Placeholder.unparsed(
                                                "max", String.valueOf(chest.pity().count())),
                                        Placeholder.unparsed(
                                                "shards",
                                                String.valueOf(
                                                        rt.profile(player.getUniqueId())
                                                                .shards())))),
                null);
        int start = shown * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < entries.size(); i++) {
            ChestDef.Entry e = entries.get(start + i);
            Optional<CosmeticDef> def = rt.cosmetic(e.cosmetic());
            Integer exchange = chest.exchange().get(e.grade());
            UUID order = UuidV7.next();
            List<Component> info =
                    List.of(
                            ui.msg()
                                    .get(
                                            "shop.chest.rate",
                                            Placeholder.unparsed("rate", e.display())));
            List<Component> hints =
                    exchange == null
                            ? List.of()
                            : List.of(
                                    ui.msg()
                                            .get(
                                                    "shop.chest.exchange",
                                                    Placeholder.unparsed(
                                                            "shards", String.valueOf(exchange))));
            var guide = new java.util.ArrayList<>(hints);
            def.ifPresent(d -> ui.equipHint(d, guide));
            ItemStack icon =
                    def.map(d -> ui.cosmeticIcon(d, info, guide))
                            .orElseGet(
                                    () ->
                                            named(
                                                    Material.PAPER,
                                                    ContentNames.component(e.cosmetic())));
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, entries.size() - start, 1, 4, COLUMNS),
                    icon,
                    exchange == null
                            ? null
                            : ev ->
                                    ui.report(
                                            player,
                                            chests.exchange(player, chest, e.cosmetic(), order)
                                                    .thenApply(MenuSupport::errorKey)));
        }
        if (shown > 0) {
            menu.button(
                    45,
                    named(Material.ARROW, ui.msg().get("shop.menu.previous")),
                    e -> showChest(player, chest, pity, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    53,
                    named(Material.ARROW, ui.msg().get("shop.menu.next")),
                    e -> showChest(player, chest, pity, shown + 1));
        }
        for (int count : List.of(1, 10)) {
            long price = count == 1 ? chest.priceSingle() : chest.priceTen();
            UUID order = UuidV7.next();
            ItemStack icon =
                    MenuSupport.icon(
                            count == 1 ? "minecraft:chest" : "minecraft:ender_chest",
                            null,
                            ui.msg()
                                    .get(
                                            "shop.chest.open",
                                            Placeholder.unparsed("count", String.valueOf(count)),
                                            Placeholder.unparsed("price", String.valueOf(price))),
                            List.of(
                                    ui.msg()
                                            .get(
                                                    "shop.menu.price",
                                                    Placeholder.unparsed(
                                                            "price", String.valueOf(price))),
                                    Component.empty(),
                                    ui.msg().get("shop.chest.open_hint")));
            icon.setAmount(count);
            menu.button(
                    count == 1 ? 48 : 50,
                    icon,
                    e ->
                            ui.confirm(
                                    player,
                                    chest.name() + " ×" + count,
                                    price,
                                    () -> {
                                        var _ =
                                                chests.open(player, chest, count, order)
                                                        .thenAccept(r -> showPulls(player, r));
                                    }));
        }
        menu.open(player);
    }

    private void showPulls(
            Player player, Result<ChestManager.Opened, PearlManager.Failure> result) {
        switch (result) {
            case Result.Err<ChestManager.Opened, PearlManager.Failure>(var f) ->
                    ui.msg().send(player, f.messageKey());
            case Result.Ok<ChestManager.Opened, PearlManager.Failure>(var opened) -> {
                for (ChestManager.Pull p : opened.pulls()) {
                    ui.msg()
                            .send(
                                    player,
                                    p.duplicate() ? "shop.chest.pull_duplicate" : "shop.chest.pull",
                                    Placeholder.unparsed("name", chests.name(p.cosmetic())),
                                    Placeholder.component(
                                            "grade",
                                            ui.msg().get("collection.grade." + p.grade().key())),
                                    Placeholder.unparsed("shards", String.valueOf(p.shards())));
                }
                player.closeInventory();
            }
        }
    }
}
