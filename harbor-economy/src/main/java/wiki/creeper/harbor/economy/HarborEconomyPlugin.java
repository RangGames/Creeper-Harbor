package wiki.creeper.harbor.economy;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.economy.api.AuctionService;
import wiki.creeper.harbor.economy.api.CraftService;
import wiki.creeper.harbor.economy.api.PriceService;
import wiki.creeper.harbor.economy.api.RepairService;
import wiki.creeper.harbor.economy.api.SaleService;
import wiki.creeper.harbor.economy.api.ShopService;
import wiki.creeper.harbor.economy.content.EconomyContent;
import wiki.creeper.harbor.economy.content.RecipeDef;
import wiki.creeper.harbor.economy.content.ShopDef;
import wiki.creeper.harbor.economy.service.AdminAlerts;
import wiki.creeper.harbor.economy.service.AuctionHouse;
import wiki.creeper.harbor.economy.service.CraftManager;
import wiki.creeper.harbor.economy.service.DialogActions;
import wiki.creeper.harbor.economy.service.EconomyCommands;
import wiki.creeper.harbor.economy.service.FishEarningsLedger;
import wiki.creeper.harbor.economy.service.FraudMonitor;
import wiki.creeper.harbor.economy.service.Kitchen;
import wiki.creeper.harbor.economy.service.LobbyStores;
import wiki.creeper.harbor.economy.service.MarketEngine;
import wiki.creeper.harbor.economy.service.RepairManager;
import wiki.creeper.harbor.economy.service.SaleApi;
import wiki.creeper.harbor.economy.service.SellMenu;
import wiki.creeper.harbor.economy.service.SellService;
import wiki.creeper.harbor.economy.service.ShopManager;
import wiki.creeper.harbor.economy.service.StationManager;
import wiki.creeper.harbor.fishing.api.FishEarnings;
import wiki.creeper.harbor.npc.api.DialogService;

/**
 * Harbor-Economy (docs 20 ch. 7): rules for gold flowing in and out on top of the Core currency
 * service. Sell prices and market rates (forecast, bulk-sale slippage), NPC shops, mailbox, repair,
 * crafting stations and recipes, auction house, bulk-buyer trades, fraudulent-trade monitoring.
 */
public final class HarborEconomyPlugin extends HarborModule {

    private @Nullable StationManager stations;
    private @Nullable Kitchen kitchen;

    @Override
    public String moduleId() {
        return "economy";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        EconomyContent.TYPES.forEach(ctx::contentType);
        ctx.contentCheck(ShopDef.TYPE, ShopDef.PRICE_CHECK);
        ctx.contentCheck(RecipeDef.TYPE, EconomyContent.RECIPE_CHECK);
        ctx.contentCheck(RecipeDef.TYPE, ServerChecks.RECIPE_VANILLA);
        ctx.contentCheck(ShopDef.TYPE, ServerChecks.SHOP_VANILLA);
        ctx.contentCheck(Balance.TYPE, ServerChecks.BALANCE);

        TradeGuard guard = api.service(TradeGuard.class).orElseThrow();
        AdminAlerts alerts = new AdminAlerts(api, ctx.tasks());
        MarketEngine market = new MarketEngine(api, ctx.tasks(), getSLF4JLogger(), alerts);
        MailManager mail = api.service(MailManager.class).orElseThrow();
        StationManager stations = new StationManager(this, api);
        this.stations = stations;
        FraudMonitor fraud = new FraudMonitor(api, ctx.tasks(), getSLF4JLogger(), alerts);
        ShopManager shops = new ShopManager(api, ctx.tasks(), mail, guard, getSLF4JLogger());
        SellService sell = new SellService(api, market, mail, guard, getSLF4JLogger());
        CraftManager craft =
                new CraftManager(api, ctx.tasks(), getSLF4JLogger(), mail, guard, stations);
        RepairManager repair = new RepairManager(api, guard, craft);
        AuctionHouse auction =
                new AuctionHouse(
                        api, ctx.tasks(), getSLF4JLogger(), market, mail, guard, fraud, stations);

        // Lobby auctions remain read-only. Core owns mailbox transactions on all backends.
        boolean lobby = api.infra().role() == ServerRole.LOBBY;
        if (lobby) {
            market.followOnly();
        }
        alerts.start();
        market.start();
        auction.start();
        SellMenu sellMenu = new SellMenu(api, ctx.tasks(), sell, mail);
        var labels = new wiki.creeper.harbor.economy.service.RecipeLabels();
        ctx.listen(labels);
        ctx.listen(new wiki.creeper.harbor.economy.service.EconomyGuides(api));
        var _ =
                ctx.tasks()
                        .later(
                                1,
                                () -> {
                                    labels.publish(api.content().snapshot());
                                    var potato =
                                            org.bukkit.inventory.ItemStack.of(
                                                    org.bukkit.Material.POTATO);
                                    var mushroom =
                                            org.bukkit.inventory.ItemStack.of(
                                                    org.bukkit.Material.BROWN_MUSHROOM);
                                    var tomato =
                                            api.content()
                                                    .snapshot()
                                                    .get(
                                                            wiki.creeper.harbor.common.content.type
                                                                    .ItemDef.TYPE,
                                                            wiki.creeper.harbor.common.id.HarborId
                                                                    .parse("item/material/tomato"))
                                                    .map(item -> api.items().create(item, 1));
                                    wiki.creeper.harbor.core.item.UsageTags.ingredient(potato);
                                    wiki.creeper.harbor.core.item.UsageTags.ingredient(mushroom);
                                    getSLF4JLogger()
                                            .info(
                                                    "Ingredient badge checks potato={} mushroom={} tomato={}",
                                                    labels.hasCookingBadge(potato),
                                                    labels.hasCookingBadge(mushroom),
                                                    tomato.map(labels::hasCookingBadge)
                                                            .orElse(false));
                                });
        if (lobby) {
            auction.viewOnly();
            LobbyStores.register(ctx, shops);
        } else {
            ctx.listen(stations);
            this.kitchen = craft.kitchen();
            ctx.listen(craft.kitchen());
            // Rebuilt again after content reloads (ContentReloadedEvent), but built once on the
            // first tick
            var _ = ctx.tasks().later(1, stations::respawn);
            api.service(DialogService.class)
                    .ifPresent(
                            dialogs ->
                                    DialogActions.register(
                                            this, dialogs, shops, craft, auction, mail, sellMenu));
            ctx.itemCustody(sellMenu::held);
            ctx.listen(sellMenu);
        }
        EconomyCommands commands =
                new EconomyCommands(
                        api, market, sell, mail, shops, repair, auction, craft, fraud, stations,
                        sellMenu);
        stations.setOpener(
                (player, station) -> {
                    switch (station.kind()) {
                        case AUCTION -> auction.open(player, "all", null, false, 0);
                        case MARKET_BOARD -> commands.openMarketBoard(player);
                        default -> craft.openStation(player, station.id());
                    }
                });
        stations.setBoardText(commands::marketBoardText);
        commands.adminCommands().forEach(ctx::adminCommand);
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            if (lobby) {
                                commands.registerLobbyCommands(event.registrar());
                            } else {
                                commands.registerPlayerCommands(event.registrar());
                            }
                        });

        var services = getServer().getServicesManager();
        services.register(
                wiki.creeper.harbor.core.api.ItemGuide.class,
                def -> {
                    var examples = labels.examples(def);
                    if (examples.isEmpty()) return java.util.List.of();
                    return java.util.List.of(
                            api.messages()
                                    .get(
                                            "tooltip.recipe",
                                            net.kyori.adventure.text.minimessage.tag.resolver
                                                    .Placeholder.unparsed(
                                                    "names", String.join(", ", examples))));
                },
                this,
                ServicePriority.Normal);
        services.register(PriceService.class, market, this, ServicePriority.Normal);
        services.register(ShopService.class, shops, this, ServicePriority.Normal);
        services.register(CraftService.class, craft, this, ServicePriority.Normal);
        services.register(AuctionService.class, auction, this, ServicePriority.Normal);
        services.register(RepairService.class, repair, this, ServicePriority.Normal);
        services.register(
                SaleService.class, new SaleApi(sell, sellMenu), this, ServicePriority.Normal);
        services.register(
                FishEarnings.class,
                new FishEarningsLedger(api.database()),
                this,
                ServicePriority.Normal);
    }

    @Override
    protected void disable() {
        Kitchen active = kitchen;
        if (active != null) active.stop();
        StationManager s = stations;
        if (s != null) {
            s.despawn();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
