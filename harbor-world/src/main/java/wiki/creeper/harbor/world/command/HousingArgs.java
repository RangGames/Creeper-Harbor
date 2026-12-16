package wiki.creeper.harbor.world.command;

import static wiki.creeper.harbor.world.command.CommandSupport.player;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.BiConsumer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.housing.HousingManager;

/** /부두 sub-commands that take an argument (browse order, text, a fixed choice, a player name). */
final class HousingArgs {

    private HousingArgs() {}

    /** /부두 둘러보기 [주간|인기|방문|새]. */
    static LiteralArgumentBuilder<CommandSourceStack> browse(HousingManager housing) {
        LiteralArgumentBuilder<CommandSourceStack> root =
                Commands.literal("둘러보기").executes(ctx -> player(ctx, p -> housing.browse(p, "인기")));
        for (String sort : List.of("주간", "인기", "방문", "새", "성장", "협업", "최근", "추천")) {
            root.then(
                    Commands.literal(sort)
                            .executes(ctx -> player(ctx, p -> housing.browse(p, sort))));
        }
        return root;
    }

    /** /부두 &lt;literal&gt; &lt;text...&gt; ("-" clears). */
    static LiteralArgumentBuilder<CommandSourceStack> text(
            String literal, BiConsumer<Player, String> action) {
        return Commands.literal(literal)
                .then(
                        Commands.argument("text", StringArgumentType.greedyString())
                                .executes(
                                        ctx ->
                                                player(
                                                        ctx,
                                                        p ->
                                                                action.accept(
                                                                        p,
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "text")))));
    }

    /** /부두 &lt;literal&gt; &lt;one of values&gt;. */
    static LiteralArgumentBuilder<CommandSourceStack> choice(
            String literal, List<String> values, BiConsumer<Player, String> action) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(literal);
        for (String v : values) {
            root.then(Commands.literal(v).executes(ctx -> player(ctx, p -> action.accept(p, v))));
        }
        return root;
    }

    /** /부두 &lt;literal&gt; &lt;player name&gt;. */
    static LiteralArgumentBuilder<CommandSourceStack> name(
            String literal, BiConsumer<Player, String> action) {
        return Commands.literal(literal)
                .then(
                        Commands.argument("name", StringArgumentType.word())
                                .executes(
                                        ctx ->
                                                player(
                                                        ctx,
                                                        p ->
                                                                action.accept(
                                                                        p,
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        ctx,
                                                                                        "name")))));
    }
}
