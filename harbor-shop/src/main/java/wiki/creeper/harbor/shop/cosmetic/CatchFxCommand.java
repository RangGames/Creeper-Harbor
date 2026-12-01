package wiki.creeper.harbor.shop.cosmetic;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.shop.ShopRuntime;

/**
 * /harbor catchfx: admins try the catch effect shader skins (proposed). {@code <skin> [grade]}
 * plays the skin in front of them now and makes their own catches use it until {@code off}; {@code
 * list} shows the skins. Needs harbor.admin.shop.catchfx.
 */
public final class CatchFxCommand {

    private final ShopRuntime rt;
    private final CatchFxPresenter presenter;

    public CatchFxCommand(ShopRuntime rt, CatchFxPresenter presenter) {
        this.rt = rt;
        this.presenter = presenter;
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("catchfx")
                .requires(src -> src.getSender().hasPermission("harbor.admin.shop.catchfx"))
                .executes(this::list)
                .then(Commands.literal("list").executes(this::list))
                .then(Commands.literal("off").executes(this::off))
                .then(
                        Commands.argument("skin", StringArgumentType.word())
                                .suggests(
                                        (c, b) -> {
                                            FxShared.CATCH_SKINS.forEach(b::suggest);
                                            return b.buildFuture();
                                        })
                                .executes(ctx -> play(ctx, Grade.LEGENDARY))
                                .then(
                                        Commands.argument("grade", StringArgumentType.word())
                                                .suggests(
                                                        (c, b) -> {
                                                            for (Grade g : Grade.values()) {
                                                                b.suggest(g.key());
                                                            }
                                                            return b.buildFuture();
                                                        })
                                                .executes(this::playGrade)));
    }

    private int list(CommandContext<CommandSourceStack> ctx) {
        rt.api()
                .messages()
                .send(
                        ctx.getSource().getSender(),
                        "shop.catchfx.list",
                        Placeholder.unparsed("skins", String.join(", ", FxShared.CATCH_SKINS)));
        return Command.SINGLE_SUCCESS;
    }

    private int off(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getSender() instanceof Player p)) {
            rt.api().messages().send(ctx.getSource().getSender(), "shop.catchfx.players_only");
            return 0;
        }
        presenter.preview(p, -1);
        rt.api().messages().send(p, "shop.catchfx.off");
        return Command.SINGLE_SUCCESS;
    }

    private int playGrade(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "grade").toUpperCase(Locale.ROOT);
        for (Grade g : Grade.values()) {
            if (g.name().equals(name)) {
                return play(ctx, g);
            }
        }
        rt.api().messages().send(ctx.getSource().getSender(), "shop.catchfx.unknown_grade");
        return 0;
    }

    private int play(CommandContext<CommandSourceStack> ctx, Grade grade) {
        if (!(ctx.getSource().getSender() instanceof Player p)) {
            rt.api().messages().send(ctx.getSource().getSender(), "shop.catchfx.players_only");
            return 0;
        }
        String name = StringArgumentType.getString(ctx, "skin").toLowerCase(Locale.ROOT);
        int skin = FxShared.catchSkin(name);
        if (skin < 0) {
            list(ctx);
            return 0;
        }
        presenter.preview(p, skin);
        presenter.play(p, skin, grade);
        rt.api()
                .messages()
                .send(
                        p,
                        "shop.catchfx.set",
                        Placeholder.unparsed("skin", name),
                        Placeholder.unparsed("grade", grade.key()));
        if (!rt.api().fx().enabled(p, FxOption.FISHING)) {
            rt.api().messages().send(p, "shop.catchfx.no_shader");
        }
        return Command.SINGLE_SUCCESS;
    }
}
