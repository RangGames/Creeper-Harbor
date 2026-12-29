package wiki.creeper.harbor.social;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.friend.FriendMenu;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.pop.PopService;
import wiki.creeper.harbor.social.profile.ProfileMenu;
import wiki.creeper.harbor.social.talk.BottleService;
import wiki.creeper.harbor.social.talk.TalkListMenu;
import wiki.creeper.harbor.social.talk.TalkService;

/** Player commands: /친구 · /인기 · /칭찬 · /팬 · /정보 · /톡 (/소라톡) · /병편지. */
final class SocialCommands {

    private static final String PERM = "harbor.social";

    private final Social social;
    private final FriendService friends;
    private final FriendMenu friendMenu;
    private final PopService pop;
    private final ProfileMenu profiles;
    private final TalkService talk;
    private final TalkListMenu talkList;
    private final BottleService bottles;

    SocialCommands(
            Social social,
            FriendService friends,
            FriendMenu friendMenu,
            PopService pop,
            ProfileMenu profiles,
            TalkService talk,
            TalkListMenu talkList,
            BottleService bottles) {
        this.social = social;
        this.friends = friends;
        this.friendMenu = friendMenu;
        this.pop = pop;
        this.profiles = profiles;
        this.talk = talk;
        this.talkList = talkList;
        this.bottles = bottles;
    }

    private static boolean player(CommandSourceStack src) {
        return src.getExecutor() instanceof Player && src.getSender().hasPermission(PERM);
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Consumer<Player> action) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            action.accept(p);
        }
        return 1;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> name() {
        return Commands.argument("name", StringArgumentType.word())
                .suggests(
                        (ctx, builder) -> {
                            String typed = builder.getRemainingLowerCase();
                            for (Player p : Bukkit.getOnlinePlayers()) {
                                if (p.getName()
                                        .toLowerCase(java.util.Locale.ROOT)
                                        .startsWith(typed)) {
                                    builder.suggest(p.getName());
                                }
                            }
                            return builder.buildFuture();
                        });
    }

    /** {@code <literal> <name>} that resolves the name and runs the action. */
    private ArgumentBuilder<CommandSourceStack, ?> named(
            String literal, BiConsumer<Player, PlayerRef> action) {
        return Commands.literal(literal).then(withName(action));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> withName(
            BiConsumer<Player, PlayerRef> action) {
        return name().executes(
                        ctx ->
                                run(
                                        ctx,
                                        p ->
                                                social.resolve(
                                                        p,
                                                        StringArgumentType.getString(ctx, "name"),
                                                        ref -> action.accept(p, ref))));
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("친구")
                        .requires(SocialCommands::player)
                        .executes(ctx -> run(ctx, friendMenu::open))
                        .then(
                                Commands.literal("친밀도")
                                        .executes(ctx -> run(ctx, p -> p.performCommand("동행 친밀도")))
                                        .then(
                                                withName(
                                                        (p, ref) ->
                                                                p.performCommand(
                                                                        "동행 친밀도 " + ref.name()))))
                        .then(named("추가", friends::request))
                        .then(named("수락", friends::accept))
                        .then(named("거절", friends::deny))
                        .then(named("삭제", friends::remove))
                        .then(named("차단", friends::block))
                        .then(named("차단해제", friends::unblock))
                        .then(
                                Commands.literal("코드")
                                        .executes(ctx -> run(ctx, friends::showCode))
                                        .then(
                                                Commands.argument("code", StringArgumentType.word())
                                                        .executes(
                                                                ctx ->
                                                                        run(
                                                                                ctx,
                                                                                p ->
                                                                                        friends
                                                                                                .byCode(
                                                                                                        p,
                                                                                                        StringArgumentType
                                                                                                                .getString(
                                                                                                                        ctx,
                                                                                                                        "code"))))))
                        .build(),
                "친구 목록·추가·수락·거절·삭제·차단, 친구 코드",
                List.of("friend"));
        commands.register(
                Commands.literal("인기")
                        .requires(SocialCommands::player)
                        .executes(
                                ctx ->
                                        run(
                                                ctx,
                                                p -> {
                                                    social.send(p, "social.heart.usage");
                                                    pop.showTop(p);
                                                }))
                        .then(Commands.literal("순위").executes(ctx -> run(ctx, pop::showTop)))
                        .then(withName((p, ref) -> pop.heart(p, ref, () -> {})))
                        .build(),
                "하루 한 번 ♥ 주기, 이번 주 인기 순위",
                List.of());
        commands.register(
                Commands.literal("칭찬")
                        .requires(SocialCommands::player)
                        .executes(
                                ctx ->
                                        run(
                                                ctx,
                                                p -> {
                                                    social.send(p, "social.praise.usage");
                                                }))
                        .then(withName((p, ref) -> pop.praise(p, ref, () -> {})))
                        .build(),
                "하루 한 번 칭찬 카드 주기",
                List.of());
        commands.register(
                Commands.literal("팬")
                        .requires(SocialCommands::player)
                        .executes(
                                ctx ->
                                        run(
                                                ctx,
                                                p -> {
                                                    social.send(p, "social.fan.usage");
                                                }))
                        .then(withName((p, ref) -> pop.toggleFan(p, ref, () -> {})))
                        .build(),
                "팬 되기·그만하기",
                List.of());
        commands.register(
                Commands.literal("정보")
                        .requires(SocialCommands::player)
                        .executes(
                                ctx ->
                                        run(
                                                ctx,
                                                p ->
                                                        profiles.open(
                                                                p,
                                                                new PlayerRef(
                                                                        p.getUniqueId(),
                                                                        p.getName()))))
                        .then(withName(profiles::open))
                        .build(),
                "내 정보 · 다른 사람 정보",
                List.of("profile"));
        commands.register(
                Commands.literal("톡")
                        .requires(SocialCommands::player)
                        .executes(ctx -> run(ctx, talkList::open))
                        .then(Commands.literal("오픈").executes(ctx -> run(ctx, talkList::openChats)))
                        .then(Commands.literal("끄기").executes(ctx -> run(ctx, talk::off)))
                        .then(Commands.literal("켜기").executes(ctx -> run(ctx, talk::toggleOn)))
                        .then(Commands.literal("나가기").executes(ctx -> run(ctx, talk::leaveLive)))
                        .then(Commands.literal("설정").executes(ctx -> run(ctx, talk::settingsLive)))
                        .then(Commands.literal("조개").executes(ctx -> run(ctx, talk::giveShell)))
                        .then(withName(talk::openDm))
                        .build(),
                "소라톡 대화방 목록·방 바꾸기, 끄기·켜기, 방 나가기, 오픈 채팅 설정, 1:1 대화, 소라톡 조개 받기",
                List.of("소라톡", "talk"));
        commands.register(
                Commands.literal("bottletest")
                        .requires(src -> src.getSender() instanceof ConsoleCommandSender)
                        .then(
                                name().executes(
                                                ctx -> {
                                                    String target =
                                                            StringArgumentType.getString(
                                                                    ctx, "name");
                                                    Player player = Bukkit.getPlayerExact(target);
                                                    if (player == null
                                                            || !player.isOnline()
                                                            || player.isDead()) {
                                                        ctx.getSource()
                                                                .getSender()
                                                                .sendMessage(
                                                                        "테스트 병편지 대상이 접속해 있지 않거나 사망 상태입니다.");
                                                        return 0;
                                                    }
                                                    bottles.testDelivery(player);
                                                    ctx.getSource()
                                                            .getSender()
                                                            .sendMessage(
                                                                    "테스트 병편지 배달 대상 "
                                                                            + player.getName());
                                                    return 1;
                                                }))
                        .build(),
                "테스트 병편지 수령 연출",
                List.of());
        commands.register(
                Commands.literal("병편지")
                        .requires(SocialCommands::player)
                        .executes(ctx -> run(ctx, bottles::open))
                        .build(),
                "병편지 쓰기·읽기",
                List.of());
    }
}
