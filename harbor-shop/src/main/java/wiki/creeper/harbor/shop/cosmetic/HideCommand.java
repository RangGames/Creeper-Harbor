package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.shop.ShopRuntime;

/**
 * {@code /치장숨기기 [나만|모두|끄기]}: hides one's own cosmetics (proposed; the HMCCosmetics "hide" toggle).
 * {@code 나만} hides them from one's own view only, {@code 모두} from everyone, {@code 끄기} shows them
 * again; without an argument it toggles between shown and hidden from everyone. The same setting is
 * in the wardrobe menu.
 */
public final class HideCommand {

    private HideCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build(
            ShopRuntime rt, CosmeticManager cosmetics) {
        return Commands.literal("치장숨기기")
                .requires(
                        src ->
                                src.getExecutor() instanceof Player
                                        && src.getSender().hasPermission("harbor.shop"))
                .executes(ctx -> run(ctx, rt, cosmetics, null))
                .then(
                        Commands.literal("나만")
                                .executes(
                                        ctx ->
                                                run(
                                                        ctx,
                                                        rt,
                                                        cosmetics,
                                                        CosmeticManager.HideMode.SELF)))
                .then(
                        Commands.literal("모두")
                                .executes(
                                        ctx ->
                                                run(
                                                        ctx,
                                                        rt,
                                                        cosmetics,
                                                        CosmeticManager.HideMode.ALL)))
                .then(
                        Commands.literal("끄기")
                                .executes(
                                        ctx ->
                                                run(
                                                        ctx,
                                                        rt,
                                                        cosmetics,
                                                        CosmeticManager.HideMode.SHOWN)));
    }

    private static int run(
            CommandContext<CommandSourceStack> ctx,
            ShopRuntime rt,
            CosmeticManager cosmetics,
            CosmeticManager.@org.jspecify.annotations.Nullable HideMode wanted) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            CosmeticManager.HideMode mode = wanted;
            if (mode == null) {
                mode =
                        cosmetics.hideMode(p.getUniqueId()) == CosmeticManager.HideMode.SHOWN
                                ? CosmeticManager.HideMode.ALL
                                : CosmeticManager.HideMode.SHOWN;
            }
            cosmetics.setHideMode(p, mode);
            rt.api().messages().send(p, messageKey(mode));
        }
        return Command.SINGLE_SUCCESS;
    }

    /** Message key announcing a hide mode. */
    public static String messageKey(CosmeticManager.HideMode mode) {
        return switch (mode) {
            case SHOWN -> "shop.cosmetics.shown";
            case SELF -> "shop.cosmetics.hidden_self";
            case ALL -> "shop.cosmetics.hidden";
        };
    }
}
