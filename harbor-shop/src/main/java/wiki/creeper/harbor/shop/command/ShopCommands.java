package wiki.creeper.harbor.shop.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.chest.ChestManager;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.donor.DonorManager;
import wiki.creeper.harbor.shop.festival.FestivalManager;
import wiki.creeper.harbor.shop.order.ShopOrders;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pearl.PearlAudit;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.ui.ShopMenus;
import wiki.creeper.harbor.shop.webhook.InboxProcessor;
import wiki.creeper.harbor.shop.webhook.Reconciler;

/**
 * /상점 · /보관함 · /패스 · /진주 · /보물함 · /선물 · /닉네임 · /축제 · /크리에이터, /harbor shop … (docs 20 12.5). Every
 * admin command is written to admin_log; fine-grained permissions are
 * harbor.admin.shop.&lt;command&gt;.
 */
public final class ShopCommands {

    private final ShopRuntime rt;
    private final ShopPurchases purchases;
    private final ShopInformation information;
    private final ShopOrders orders;
    private final ShopMenus menus;
    private final ShopAdminCommands admin;

    public ShopCommands(
            ShopRuntime rt,
            PearlManager pearls,
            CosmeticManager cosmetics,
            PassManager passes,
            ChestManager chests,
            DonorManager donors,
            FestivalManager festivals,
            ShopOrders orders,
            ShopMenus menus,
            InboxProcessor inbox,
            Reconciler reconciler,
            PearlAudit audit) {
        this.rt = rt;
        purchases = new ShopPurchases(rt, orders);
        information = new ShopInformation(rt, festivals);
        this.orders = orders;
        this.menus = menus;
        this.admin =
                new ShopAdminCommands(
                        rt, pearls, cosmetics, passes, chests, donors, inbox, reconciler, audit);
    }

    // ------------------------------------------------------------------ player commands

    public void registerPlayerCommands(Commands commands) {
        LiteralArgumentBuilder<CommandSourceStack> shop =
                player("상점", "harbor.shop", p -> menus.openShop(p, ShopMenus.Tab.ROTATION));
        for (ShopMenus.Tab tab : ShopMenus.Tab.values()) {
            shop.then(
                    Commands.literal(tabCommand(tab))
                            .executes(ctx -> run(ctx, p -> menus.openShop(p, tab))));
        }
        commands.register(shop.build(), "진주 상점", List.of("진주상점"));
        commands.register(
                player("청약철회", "harbor.shop", menus::openReturns).build(),
                "미사용 진주 상품 청약철회",
                List.of());
        commands.register(
                player("보관함", "harbor.shop", p -> menus.openWardrobe(p, null)).build(),
                "코스메틱 보관함·장착",
                List.of());
        commands.register(
                player("패스", "harbor.shop", p -> menus.openPass(p, -1)).build(),
                "시즌 패스 「항해 일지」",
                List.of());
        commands.register(
                player("진주", "harbor.shop", information::pearls).build(), "진주 잔액·내역", List.of());
        commands.register(
                player("보물함", "harbor.shop.chest", menus::openChest).build(), "진주 보물함", List.of());
        commands.register(
                player("축제", "harbor.shop", information::festival).build(), "항구 축제", List.of());
        var target =
                Commands.argument("받는사람", StringArgumentType.word())
                        .executes(
                                ctx ->
                                        run(
                                                ctx,
                                                p ->
                                                        purchases.gift(
                                                                p,
                                                                StringArgumentType.getString(
                                                                        ctx, "받는사람"),
                                                                null)))
                        .suggests(
                                (c, b) -> {
                                    String prefix = b.getRemainingLowerCase();
                                    if (c.getSource().getExecutor() instanceof Player viewer) {
                                        for (Player other : Bukkit.getOnlinePlayers()) {
                                            if (!viewer.equals(other)
                                                    && viewer.canSee(other)
                                                    && other.getName()
                                                            .toLowerCase(Locale.ROOT)
                                                            .startsWith(prefix))
                                                b.suggest(other.getName());
                                        }
                                    }
                                    return b.buildFuture();
                                })
                        .then(
                                GiftNames.argument(rt, purchases::giftable)
                                        .executes(
                                                ctx ->
                                                        run(
                                                                ctx,
                                                                p ->
                                                                        purchases.gift(
                                                                                p,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "받는사람"),
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "상품명")))));
        commands.register(
                player("선물", "harbor.shop", purchases::gift).then(target).build(),
                "코스메틱 선물하기",
                List.of());
        commands.register(
                player("닉네임", "harbor.shop", purchases::changeName)
                        .then(
                                Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(
                                                ctx ->
                                                        run(
                                                                ctx,
                                                                p ->
                                                                        purchases.changeName(
                                                                                p,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "name")))))
                        .build(),
                "닉네임 표시 변경권",
                List.of());
        commands.register(
                player(
                                "크리에이터",
                                "harbor.shop",
                                p -> rt.api().messages().send(p, "shop.creator.usage"))
                        .then(
                                Commands.argument("code", StringArgumentType.word())
                                        .executes(
                                                ctx ->
                                                        run(
                                                                ctx,
                                                                p ->
                                                                        report(
                                                                                p,
                                                                                orders
                                                                                        .supportCreator(
                                                                                                p,
                                                                                                StringArgumentType
                                                                                                        .getString(
                                                                                                                ctx,
                                                                                                                "code"))))))
                        .build(),
                "크리에이터 코드 등록",
                List.of());
    }

    /** Subcommand name for a /상점 tab (Korean, no spaces). */
    private static String tabCommand(ShopMenus.Tab tab) {
        return switch (tab) {
            case ROTATION -> "진열";
            case PERMANENT -> "상시";
            case SEASON -> "시즌";
            case BUNDLE -> "묶음";
        };
    }

    private static LiteralArgumentBuilder<CommandSourceStack> player(
            String name, String permission, Consumer<Player> action) {
        return Commands.literal(name)
                .requires(
                        src ->
                                src.getExecutor() instanceof Player
                                        && src.getSender().hasPermission(permission))
                .executes(ctx -> run(ctx, action));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Consumer<Player> action) {
        if (ctx.getSource().getExecutor() instanceof Player player) {
            action.accept(player);
        }
        return Command.SINGLE_SUCCESS;
    }

    private void report(CommandSender sender, CompletableFuture<Optional<String>> result) {
        var _ =
                result.thenAccept(
                        error -> rt.api().messages().send(sender, error.orElse("shop.done")));
    }

    // ------------------------------------------------------------------ admin commands

    /**
     * /harbor shop … (Core gates it with harbor.admin.shop; subcommands require
     * harbor.admin.shop.&lt;command&gt;).
     */
    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        return admin.build();
    }
}
