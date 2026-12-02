package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.shop.ShopRuntime;

/**
 * {@code /치장숨기기}: toggles hiding one's own cosmetics (proposed; the HMCCosmetics "hide" toggle).
 * The same toggle is in the wardrobe menu.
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
                .executes(
                        ctx -> {
                            if (ctx.getSource().getExecutor() instanceof Player p) {
                                boolean hide = !cosmetics.hidden(p.getUniqueId());
                                cosmetics.setHidden(p, hide);
                                rt.api()
                                        .messages()
                                        .send(
                                                p,
                                                hide
                                                        ? "shop.cosmetics.hidden"
                                                        : "shop.cosmetics.shown");
                            }
                            return Command.SINGLE_SUCCESS;
                        });
    }
}
