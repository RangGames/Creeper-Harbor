package wiki.creeper.harbor.world.command;

import static wiki.creeper.harbor.world.command.CommandSupport.player;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.DecorManager;
import wiki.creeper.harbor.world.housing.HousingManager;

/** Player dock commands and their arguments. */
final class HousingArgs {

    private HousingArgs() {}

    private static RequiredArgumentBuilder<CommandSourceStack, String> playerName() {
        return Commands.argument("name", StringArgumentType.word())
                .suggests(
                        (ctx, builder) -> {
                            if (ctx.getSource().getExecutor() instanceof Player viewer) {
                                String typed = builder.getRemainingLowerCase();
                                for (Player other : Bukkit.getOnlinePlayers()) {
                                    if (!viewer.equals(other)
                                            && viewer.canSee(other)
                                            && other.getName()
                                                    .toLowerCase(Locale.ROOT)
                                                    .startsWith(typed)) {
                                        builder.suggest(other.getName());
                                    }
                                }
                            }
                            return builder.buildFuture();
                        });
    }

    static void register(
            Commands commands, WorldKit kit, HousingManager housing, DecorManager decor) {
        commands.register(
                Commands.literal("부두")
                        .requires(src -> src.getSender().hasPermission("harbor.world.housing"))
                        .executes(ctx -> player(ctx, housing::openMenu))
                        .then(Commands.literal("이동").executes(ctx -> player(ctx, housing::home)))
                        .then(
                                Commands.literal("성장")
                                        .executes(ctx -> player(ctx, housing::progress)))
                        .then(
                                Commands.literal("통계")
                                        .executes(ctx -> player(ctx, housing::activity)))
                        .then(list("순위", "성장", housing))
                        .then(list("협업", "협업", housing))
                        .then(list("최근", "최근", housing))
                        .then(list("추천목록", "추천", housing))
                        .then(
                                Commands.literal("목록")
                                        .executes(ctx -> player(ctx, housing::resumeBrowse)))
                        .then(
                                text("검색", housing::search)
                                        .executes(ctx -> player(ctx, p -> housing.search(p, ""))))
                        .then(
                                Commands.literal("메뉴")
                                        .executes(ctx -> player(ctx, housing::openMenu)))
                        .then(Commands.literal("정보").executes(ctx -> player(ctx, housing::info)))
                        .then(browse(housing))
                        .then(Commands.literal("경계").executes(ctx -> player(ctx, housing::border)))
                        .then(Commands.literal("확장").executes(ctx -> player(ctx, housing::expand)))
                        .then(
                                Commands.literal("랜덤")
                                        .executes(ctx -> player(ctx, housing::randomVisit)))
                        .then(
                                Commands.literal("방명록")
                                        .executes(ctx -> player(ctx, housing::guestbook))
                                        .then(text("쓰기", housing::writeGuestbook)))
                        .then(text("이름", housing::setName))
                        .then(text("인사말", housing::setGreeting))
                        .then(choice("시간", List.of("새벽", "낮", "노을", "밤", "기본"), housing::setTime))
                        .then(choice("날씨", List.of("맑음", "비", "기본"), housing::setWeather))
                        .then(name("추방", (p, n) -> housing.kick(p, n)))
                        .then(name("차단", (p, n) -> housing.ban(p, n, true)))
                        .then(name("차단해제", (p, n) -> housing.ban(p, n, false)))
                        .then(
                                Commands.literal("방문")
                                        .executes(
                                                ctx -> player(ctx, p -> housing.browse(p, "인기", 1)))
                                        .then(
                                                playerName()
                                                        .executes(
                                                                ctx ->
                                                                        player(
                                                                                ctx,
                                                                                p ->
                                                                                        housing
                                                                                                .visit(
                                                                                                        p,
                                                                                                        StringArgumentType
                                                                                                                .getString(
                                                                                                                        ctx,
                                                                                                                        "name"))))))
                        .then(
                                Commands.literal("설정")
                                        .executes(ctx -> player(ctx, housing::settings)))
                        .then(Commands.literal("좋아요").executes(ctx -> player(ctx, housing::like)))
                        .then(
                                Commands.literal("입구")
                                        .executes(ctx -> player(ctx, housing::setSpawn)))
                        .then(
                                Commands.literal("도구")
                                        .executes(ctx -> player(ctx, decor::buildingTool)))
                        .then(
                                Commands.literal("보관함")
                                        .executes(ctx -> player(ctx, decor::openPalette)))
                        .then(
                                Commands.literal("장식")
                                        .executes(ctx -> player(ctx, decor::openPalette)))
                        .then(Commands.literal("상점").executes(ctx -> player(ctx, decor::openShop)))
                        .then(Commands.literal("나가기").executes(ctx -> player(ctx, housing::leave)))
                        .then(visitors(kit, housing))
                        .build(),
                "나의 항구",
                List.of("섬", "나의항구", "항구"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> visitors(
            WorldKit kit, HousingManager housing) {
        com.mojang.brigadier.Command<CommandSourceStack> help =
                ctx -> player(ctx, p -> kit.send(p, "world.housing.visitor_usage"));
        return Commands.literal("방문자")
                .executes(help)
                .then(name("추가", (p, target) -> housing.member(p, target, true)).executes(help))
                .then(name("제거", (p, target) -> housing.member(p, target, false)).executes(help));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> list(
            String command, String sort, HousingManager housing) {
        return Commands.literal(command)
                .executes(ctx -> player(ctx, p -> housing.browse(p, sort, 1)))
                .then(
                        Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(
                                        ctx ->
                                                player(
                                                        ctx,
                                                        p ->
                                                                housing.browse(
                                                                        p,
                                                                        sort,
                                                                        IntegerArgumentType
                                                                                .getInteger(
                                                                                        ctx,
                                                                                        "page")))));
    }

    /** Browse public and personal tabs, optionally starting at a one-based page. */
    static LiteralArgumentBuilder<CommandSourceStack> browse(HousingManager housing) {
        LiteralArgumentBuilder<CommandSourceStack> root = list("둘러보기", "인기", housing);
        for (String sort : List.of("주간", "인기", "방문", "새", "성장", "협업", "최근", "추천")) {
            root.then(list(sort, sort, housing));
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
                        playerName()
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
