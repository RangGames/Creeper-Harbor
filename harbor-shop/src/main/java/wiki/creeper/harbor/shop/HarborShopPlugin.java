package wiki.creeper.harbor.shop;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.io.IOException;
import java.util.UUID;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.yaml.YamlDefaults;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.shop.api.CosmeticService;
import wiki.creeper.harbor.shop.api.DonorService;
import wiki.creeper.harbor.shop.api.PassHudService;
import wiki.creeper.harbor.shop.api.PearlService;
import wiki.creeper.harbor.shop.api.SeasonPassService;
import wiki.creeper.harbor.shop.bridge.CollectionBridge;
import wiki.creeper.harbor.shop.bridge.FishingBridge;
import wiki.creeper.harbor.shop.bridge.WorldShipSkins;
import wiki.creeper.harbor.shop.chest.ChestManager;
import wiki.creeper.harbor.shop.command.ShopCommands;
import wiki.creeper.harbor.shop.content.ShopContent;
import wiki.creeper.harbor.shop.cosmetic.AccessoryManager;
import wiki.creeper.harbor.shop.cosmetic.ChatDecor;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.cosmetic.DyeManager;
import wiki.creeper.harbor.shop.cosmetic.EmoteManager;
import wiki.creeper.harbor.shop.cosmetic.EmoteWheelScreen;
import wiki.creeper.harbor.shop.cosmetic.FlagRewards;
import wiki.creeper.harbor.shop.cosmetic.HideCommand;
import wiki.creeper.harbor.shop.cosmetic.NameTagManager;
import wiki.creeper.harbor.shop.cosmetic.OutfitManager;
import wiki.creeper.harbor.shop.cosmetic.PetManager;
import wiki.creeper.harbor.shop.cosmetic.WardrobePreview;
import wiki.creeper.harbor.shop.data.CosmeticDyes;
import wiki.creeper.harbor.shop.data.EmoteWheel;
import wiki.creeper.harbor.shop.donor.DonorManager;
import wiki.creeper.harbor.shop.festival.FestivalManager;
import wiki.creeper.harbor.shop.order.ShopOrders;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pass.PassSeasonHook;
import wiki.creeper.harbor.shop.pearl.PearlAudit;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.ui.ShopMenus;
import wiki.creeper.harbor.shop.webhook.InboxProcessor;
import wiki.creeper.harbor.shop.webhook.PaymentProcessor;
import wiki.creeper.harbor.shop.webhook.PearlDiscord;
import wiki.creeper.harbor.shop.webhook.PearlEndpoint;
import wiki.creeper.harbor.shop.webhook.Reconciler;
import wiki.creeper.harbor.shop.webhook.SignatureVerifier;
import wiki.creeper.harbor.shop.webhook.SiteGrants;
import wiki.creeper.harbor.shop.webhook.WebhookIntake;
import wiki.creeper.harbor.shop.webhook.WebhookServer;

/**
 * Harbor-Shop (docs 20 ch. 12): the paid currency pearls and where they are spent (cosmetic shop,
 * season pass, pearl chest), donor tier subscriptions, and Tebex payment intake. Principles from
 * '6. BM plan' ch. 1: pearls cannot be exchanged for gold, water scales or fish; paid products
 * cannot be traded or auctioned; cosmetics are owned permanently; odds are published; payment never
 * improves performance.
 */
public final class HarborShopPlugin extends HarborModule {

    private @Nullable WebhookServer webhook;
    private @Nullable PearlEndpoint pearlEndpoint;
    private @Nullable SiteGrants siteGrants;
    private @Nullable PearlDiscord pearlDiscord;
    private @Nullable PetManager pets;
    private @Nullable EmoteManager emotes;
    private @Nullable AccessoryManager accessories;
    private @Nullable WardrobePreview previews;
    private @Nullable NameTagManager nameTags;

    @Override
    public String moduleId() {
        return "shop";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        ShopContent.TYPES.forEach(ctx::contentType);
        ShopContent.registerChecks(ctx::contentCheck);
        ctx.playerComponent(ShopRuntime.COMPONENT);
        ctx.playerComponent(CosmeticDyes.COMPONENT);
        ctx.playerComponent(EmoteWheel.COMPONENT);
        saveDefaultConfig();
        // Fill in config entries added in a new version (server values and comments are kept)
        try (java.io.InputStream in = getResource("config.yml")) {
            YamlDefaults.Result filled =
                    YamlDefaults.fillFile(getDataFolder().toPath().resolve("config.yml"), in);
            if (filled.changed()) {
                getSLF4JLogger()
                        .warn("config.yml에 새 설정 항목을 추가했습니다 (기본값, 원본은 .bak): {}", filled.added());
                reloadConfig();
            }
        } catch (java.io.IOException e) {
            getSLF4JLogger().warn("config.yml 새 항목을 채우지 못했습니다: {}", String.valueOf(e));
        }
        FileConfiguration config = getConfig();

        ShopRuntime rt = new ShopRuntime(api, ctx.tasks(), getSLF4JLogger());
        PearlManager pearls = new PearlManager(rt);
        CosmeticManager cosmetics = new CosmeticManager(rt);
        DonorManager donors = new DonorManager(rt, cosmetics);
        PassManager passes = new PassManager(rt, pearls, cosmetics);
        ChestManager chests = new ChestManager(rt, pearls, cosmetics);
        FestivalManager festivals = new FestivalManager(rt, cosmetics);
        ShopOrders orders = new ShopOrders(rt, pearls, cosmetics, donors);
        PetManager petManager = new PetManager(this, rt, cosmetics);
        pets = petManager;
        DyeManager dyes = new DyeManager(rt);
        OutfitManager outfits = new OutfitManager(rt, cosmetics, dyes);
        EmoteManager emoteManager = new EmoteManager(rt, outfits);
        emotes = emoteManager;
        AccessoryManager accessoryManager = new AccessoryManager(this, rt, cosmetics, dyes);
        accessories = accessoryManager;
        ShopListener listener = new ShopListener(rt, pearls, cosmetics, donors, passes, festivals);

        PaymentProcessor payments =
                new PaymentProcessor(
                        rt,
                        pearls,
                        new PaymentProcessor.Hooks() {
                            @Override
                            public void donorChanged(UUID player) {
                                donors.refresh(player);
                            }

                            @Override
                            public void festival(FestivalManager.Contribution contribution) {
                                festivals.afterContribution(contribution);
                            }

                            @Override
                            public void cosmeticsChanged(UUID player) {
                                var _ = cosmetics.refresh(player);
                            }
                        });
        InboxProcessor inbox = new InboxProcessor(rt, payments);
        Reconciler reconciler =
                new Reconciler(
                        rt,
                        inbox,
                        config.getString("tebex.secret", ""),
                        config.getString("tebex.payments_url", "https://plugin.tebex.io/payments"));
        PearlAudit audit = new PearlAudit(rt);

        ctx.listen(cosmetics);
        ctx.listen(new FlagRewards(rt, cosmetics));
        ctx.listen(passes);
        ctx.listen(petManager);
        ctx.listen(outfits);
        ctx.listen(emoteManager);
        ctx.listen(new EmoteWheelScreen(rt, emoteManager, cosmetics));
        ctx.listen(accessoryManager);
        NameTagManager nameTagManager = new NameTagManager(rt, cosmetics);
        nameTags = nameTagManager;
        ctx.listen(nameTagManager);
        new ChatDecor(rt).register(this);
        ctx.listen(listener);
        SeasonServices.hooks().register(this, new PassSeasonHook(rt, pearls));

        listener.start();
        donors.start();
        festivals.start();
        petManager.start();
        rt.bannedWords().start();
        accessoryManager.start();
        nameTagManager.start();
        audit.schedule();

        if (config.getBoolean("pearl_discord.enabled", false)) {
            try {
                String url =
                        SiteGrants.readToken(
                                config.getString("pearl_discord.webhook_file", ""), null);
                var discord = new PearlDiscord(rt, url);
                pearlDiscord = discord;
                rt.setPaymentWarning(discord::warn);
                rt.log().info("진주 디스코드 알림 시작");
            } catch (IOException | IllegalArgumentException | SecurityException e) {
                rt.log().error("진주 디스코드 알림 설정을 확인하세요.");
            }
        }
        if (config.getBoolean("site_grants.enabled", false)) {
            try {
                String token =
                        SiteGrants.readToken(
                                config.getString("site_grants.token_file", ""),
                                System.getenv("GRANT_API_TOKEN"));
                siteGrants = SiteGrants.start(rt, pearls, token);
                rt.log().info("웹 후원 지급 대기열 연동 시작");
            } catch (IOException | IllegalArgumentException | SecurityException e) {
                rt.log().error("웹 후원 지급 연동에 필요한 GRANT_API_TOKEN 설정을 확인하세요.");
            }
        }
        if (config.getBoolean("web_pearls.enabled", false)) {
            String token = System.getenv("HARBOR_PEARL_TOKEN");
            try {
                pearlEndpoint =
                        new PearlEndpoint(
                                config.getInt("web_pearls.port", 8766),
                                token == null ? "" : token,
                                PearlEndpoint.handler(rt, pearls));
            } catch (IOException | IllegalArgumentException e) {
                getSLF4JLogger().error("진주 지급 API를 시작하지 못했습니다. 토큰과 포트를 확인하세요.");
            }
        }
        boolean webhookEnabled = config.getBoolean("webhook.enabled", false);
        if (webhookEnabled) {
            startWebhook(config, rt, inbox);
            reconciler.schedule();
        }
        if (webhookEnabled && config.getBoolean("webhook.process_inbox", true)) {
            inbox.start();
        }

        ShopMenus menus = new ShopMenus(rt, orders, cosmetics, passes, chests, pearls);
        WardrobePreview preview = new WardrobePreview(this, rt, dyes);
        previews = preview;
        ctx.listen(preview);
        menus.setPreview(preview);
        menus.setDyes(dyes);
        ShopCommands commands =
                new ShopCommands(
                        rt,
                        pearls,
                        cosmetics,
                        passes,
                        chests,
                        donors,
                        festivals,
                        orders,
                        menus,
                        inbox,
                        reconciler,
                        audit);
        ctx.adminCommand(commands.adminCommand());
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            commands.registerPlayerCommands(event.registrar());
                            event.registrar()
                                    .register(
                                            emoteManager.command().build(),
                                            "이모트 쓰기",
                                            java.util.List.of());
                            event.registrar()
                                    .register(
                                            HideCommand.build(rt, cosmetics).build(),
                                            "내 치장 숨기기·보이기",
                                            java.util.List.of());
                            event.registrar()
                                    .register(
                                            petManager.options().command().build(),
                                            "펫 돌보기 (이름·교감 설정)",
                                            java.util.List.of());
                        });

        var services = getServer().getServicesManager();
        services.register(PearlService.class, pearls, this, ServicePriority.Normal);
        services.register(CosmeticService.class, cosmetics, this, ServicePriority.Normal);
        services.register(DonorService.class, donors, this, ServicePriority.Normal);
        services.register(PassHudService.class, passes::hudLine, this, ServicePriority.Normal);
        services.register(SeasonPassService.class, passes, this, ServicePriority.Normal);
        // Fishing / Collection are optional: the lobby runs Shop for cosmetics without them
        var plugins = getServer().getPluginManager();
        if (plugins.isPluginEnabled("Harbor-Fishing")) {
            FishingBridge.register(this, ctx, rt, passes, petManager.reactions());
        }
        if (plugins.isPluginEnabled("Harbor-Collection")) {
            CollectionBridge.register(this, ctx, rt, cosmetics, orders);
        }
        if (getServer().getPluginManager().isPluginEnabled("Harbor-World")) {
            WorldShipSkins.register(this, cosmetics);
        }
    }

    private void startWebhook(FileConfiguration config, ShopRuntime rt, InboxProcessor inbox) {
        String secret = config.getString("webhook.secret", "");
        if (secret.isBlank()) {
            getSLF4JLogger().warn("webhook.secret이 비어 있어 모든 웹훅을 거부합니다");
        }
        WebhookIntake intake =
                new WebhookIntake(
                        SignatureVerifier.create(
                                config.getString("webhook.signature", "tebex_v1"), secret),
                        inbox);
        WebhookServer server =
                new WebhookServer(
                        intake,
                        inbox::signal,
                        config.getStringList("webhook.allowed_ips"),
                        rt.log());
        try {
            server.start(
                    config.getString("webhook.bind", "127.0.0.1"),
                    config.getInt("webhook.port", 8765),
                    config.getString("webhook.path", "/tebex/webhook"));
            webhook = server;
        } catch (IOException e) {
            getSLF4JLogger().error("웹훅 수신기를 열지 못했습니다", e);
        }
    }

    @Override
    protected void disable() {
        PearlDiscord discord = pearlDiscord;
        if (discord != null) discord.close();
        SiteGrants sync = siteGrants;
        if (sync != null) sync.close();
        PearlEndpoint endpoint = pearlEndpoint;
        if (endpoint != null) endpoint.close();
        WebhookServer server = webhook;
        if (server != null) {
            server.stop();
        }
        PetManager p = pets;
        if (p != null) {
            p.stop();
        }
        EmoteManager e = emotes;
        if (e != null) {
            e.stop();
        }
        AccessoryManager a = accessories;
        if (a != null) {
            a.stop();
        }
        NameTagManager n = nameTags;
        if (n != null) {
            n.stop();
        }
        WardrobePreview w = previews;
        if (w != null) {
            w.stop();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
