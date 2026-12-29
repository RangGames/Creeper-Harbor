package wiki.creeper.harbor.world.ship;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ShipState;
import wiki.creeper.harbor.world.api.UpgradePath;
import wiki.creeper.harbor.world.content.ShipDef;

/**
 * Shipyard screen (docs 20 8.4, '12. world · housing · traps' chapter 3 shipyard: ship purchase,
 * upgrade, repair). A purchase runs the payment (SHIP_PURCHASE) and the ships row insert in one
 * transaction after a confirmation Dialog. Both screens have three rows: the ship list is centred
 * in the middle row (at most {@link #MAX_SHIPS}); the manage screen has the three upgrade paths
 * next to each other and the repair apart from them in the middle row, and the deed in the bottom
 * row. Main thread only.
 */
final class ShipyardMenu {

    /** Ships shown: the middle row without its first and last slot. */
    private static final int MAX_SHIPS = 7;

    private final WorldKit kit;
    private final ShipManager ships;

    ShipyardMenu(WorldKit kit, ShipManager ships) {
        this.kit = kit;
        this.ships = ships;
    }

    void open(Player player) {
        MessageService msg = kit.api().messages();
        List<ShipDef> defs =
                new ArrayList<>(kit.api().content().snapshot().all(ShipDef.TYPE).values());
        defs.sort(Comparator.comparingLong(ShipDef::price));
        Menu menu = new Menu(msg.get("world.yard.title"), 3);
        List<ShipDef> shown = new ArrayList<>();
        for (ShipDef def : defs) {
            if (shown.size() >= MAX_SHIPS) {
                break;
            }
            if (def.price() > 0 || owned(player, def).isPresent()) {
                shown.add(def);
            }
        }
        // Centred in the middle row
        int index = 0;
        for (ShipDef def : shown) {
            Optional<ShipRepository.Row> row = owned(player, def);
            List<Component> lore = new ArrayList<>();
            lore.add(
                    msg.get(
                            "world.yard.lore.speed",
                            Placeholder.unparsed(
                                    "value", String.valueOf(Math.round(def.speed() * 100)))));
            lore.add(
                    msg.get(
                            "world.yard.lore.cargo",
                            Placeholder.unparsed("value", String.valueOf(def.cargo()))));
            lore.add(
                    msg.get(
                            "world.yard.lore.durability",
                            Placeholder.unparsed("value", String.valueOf(def.durability()))));
            if (MarineTrade.standardHull(def.id().name()))
                lore.add(msg.get("world.ocean." + def.id().name()));
            if (row.isPresent()) {
                ShipRepository.Row r = row.get();
                lore.add(
                        msg.get(
                                r.state() == ShipState.WRECKED
                                        ? "world.yard.lore.wrecked"
                                        : "world.yard.lore.owned",
                                Placeholder.unparsed("durability", String.valueOf(r.durability())),
                                Placeholder.unparsed(
                                        "max",
                                        String.valueOf(
                                                ShipMath.maxDurability(def, r.upgrades())))));
                lore.add(
                        msg.get(
                                "world.ocean.mileage",
                                Placeholder.unparsed(
                                        "distance", Long.toString((long) r.log.metres())),
                                Placeholder.unparsed(
                                        "penalty",
                                        String.valueOf(
                                                HullLog.penalty(
                                                        r.durability(),
                                                        ShipMath.maxDurability(
                                                                def, r.upgrades()))))));
                lore.add(msg.get("world.ocean.maintenance"));
                lore.add(Component.empty());
                lore.add(msg.get("world.yard.lore.manage"));
            } else {
                lore.add(
                        msg.get(
                                "world.yard.lore.price",
                                Placeholder.unparsed("price", ShipMaterials.gold(def.price()))));
                String req = ships.requirement(player, def);
                if (req != null) {
                    lore.add(
                            msg.get(
                                    req,
                                    Placeholder.unparsed(
                                            "level", String.valueOf(def.requires().level())),
                                    Placeholder.unparsed(
                                            "tier", String.valueOf(def.requires().jobTier()))));
                }
                lore.add(Component.empty());
                lore.add(msg.get("world.yard.lore.buy"));
                var recipe = def.craft();
                if (recipe != null) {
                    lore.add(
                            msg.get(
                                    "world.yard.craft.action",
                                    Placeholder.unparsed(
                                            "price", ShipMaterials.gold(recipe.gold()))));
                    lore.addAll(ShipMaterials.lines(kit, player, recipe));
                }
            }
            ItemStack icon = Icons.of(base(def), Component.text(def.name()), lore, null);
            int position =
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            index++, shown.size(), 1, 1, MAX_SHIPS);
            menu.selected(position, row.isPresent());
            menu.button(
                    position,
                    icon,
                    e -> {
                        if (row.isPresent()) {
                            manage(player, def, row.get());
                        } else if (e.isRightClick() && def.craft() != null) {
                            confirmBuy(player, def, true);
                        } else if (e.isLeftClick()) {
                            confirmBuy(player, def, false);
                        }
                    });
        }
        menu.open(player);
        if (menu.equals(player.getOpenInventory().getTopInventory().getHolder()))
            kit.journey(player, "yard");
    }

    /** The player's ship of this type, if they have one. */
    private Optional<ShipRepository.Row> owned(Player player, ShipDef def) {
        return ships.rows(player.getUniqueId()).stream()
                .filter(r -> r.type().equals(def.id()))
                .findFirst();
    }

    private ItemStack base(ShipDef def) {
        return kit.api()
                .content()
                .snapshot()
                .get(ItemDef.TYPE, def.item().id())
                .map(d -> kit.api().items().create(d, 1))
                .orElse(ItemStack.of(Material.OAK_BOAT));
    }

    private void confirmBuy(Player player, ShipDef def, boolean materials) {
        player.closeInventory();
        MessageService msg = kit.api().messages();
        var recipe = materials ? def.craft() : null;
        if (materials && recipe == null) return;
        long price = recipe == null ? def.price() : recipe.gold();
        List<Component> body = new ArrayList<>();
        body.add(
                msg.get(
                        materials ? "world.yard.craft.body" : "world.yard.buy_body",
                        Placeholder.unparsed("name", def.name()),
                        Placeholder.unparsed("price", ShipMaterials.gold(price))));
        if (recipe != null) body.addAll(ShipMaterials.lines(kit, player, recipe));
        kit.api()
                .dialogs()
                .confirm(
                        player,
                        msg.get(materials ? "world.yard.craft.title" : "world.yard.buy_title"),
                        body,
                        msg.get(materials ? "world.yard.craft.yes" : "world.yard.yes"),
                        msg.get("world.yard.no"),
                        ok -> {
                            if (ok) {
                                ships.buy(player, def, materials);
                            }
                        });
    }

    private void manage(Player player, ShipDef def, ShipRepository.Row row) {
        MessageService msg = kit.api().messages();
        Menu menu =
                new Menu(
                        msg.get(
                                "world.yard.manage_title",
                                Placeholder.unparsed("name", def.name())),
                        3);
        menu.band(2);
        int slot = 11;
        for (UpgradePath path : UpgradePath.values()) {
            int level = row.upgrades().getOrDefault(path, 0);
            int max = def.maxUpgrade(path);
            List<Component> lore = new ArrayList<>();
            lore.add(
                    msg.get(
                            "world.yard.lore.level",
                            Placeholder.unparsed("level", String.valueOf(level)),
                            Placeholder.unparsed("max", String.valueOf(max))));
            if (path == UpgradePath.SPEED) {
                lore.add(
                        msg.get(
                                "world.yard.comparison",
                                Placeholder.unparsed(
                                        "before",
                                        Long.toString(
                                                Math.round(
                                                        100
                                                                * (1
                                                                        + def.speed()
                                                                        + def.upgradeValue(
                                                                                path, level))))),
                                Placeholder.unparsed(
                                        "after",
                                        Long.toString(
                                                Math.round(
                                                        100
                                                                * (1
                                                                        + def.speed()
                                                                        + def.upgradeValue(
                                                                                path,
                                                                                Math.min(
                                                                                        max,
                                                                                        level
                                                                                                + 1))))))));
            }
            if (level < max && def.price() > 0) {
                long cost = ShipMath.upgradeCost(def, kit.balance().upgradeCost(level + 1));
                lore.add(
                        msg.get(
                                "world.yard.lore.price",
                                Placeholder.unparsed("price", String.valueOf(cost))));
                lore.add(Component.empty());
                lore.add(msg.get("world.yard.lore.upgrade"));
            }
            Material icon =
                    switch (path) {
                        case SPEED -> Material.FEATHER;
                        case CARGO -> Material.CHEST;
                        case HULL -> Material.IRON_CHESTPLATE;
                    };
            menu.button(
                    slot,
                    Icons.of(icon, msg.get("world.yard.path." + path.key()), lore),
                    e -> {
                        player.closeInventory();
                        ships.upgrade(player, row, path);
                    });
            slot++;
        }
        long quote = ships.repairQuote(player, row);
        menu.button(
                15,
                Icons.of(
                        Material.ANVIL,
                        msg.get("world.yard.repair"),
                        List.of(
                                Component.empty(),
                                msg.get(
                                        "economy.repair.body",
                                        Placeholder.unparsed(
                                                "used",
                                                String.valueOf(
                                                        ShipMath.maxDurability(def, row.upgrades())
                                                                - row.durability())),
                                        Placeholder.unparsed(
                                                "maximum",
                                                String.valueOf(
                                                        ShipMath.maxDurability(
                                                                def, row.upgrades()))),
                                        Placeholder.unparsed("cost", String.valueOf(quote))),
                                msg.get("world.yard.lore.repair"))),
                e -> {
                    player.closeInventory();
                    ships.repair(player, row);
                });
        menu.button(
                22,
                Icons.of(Material.PAPER, msg.get("world.yard.deed"), List.of()),
                e -> {
                    player.closeInventory();
                    ships.giveDeed(player, def, row.shipId());
                });
        menu.open(player);
    }
}
