package wiki.creeper.harbor.season.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.SeasonContentView;
import wiki.creeper.harbor.season.api.League;
import wiki.creeper.harbor.season.api.OwnedTitle;
import wiki.creeper.harbor.season.api.SeasonNames;
import wiki.creeper.harbor.season.api.SeasonPhase;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.clock.SeasonClockManager;
import wiki.creeper.harbor.season.content.RankingBoardDef;
import wiki.creeper.harbor.season.content.TitleDef;
import wiki.creeper.harbor.season.ranking.RankingManager;
import wiki.creeper.harbor.season.title.TitleManager;
import wiki.creeper.harbor.season.ui.Formats;
import wiki.creeper.harbor.season.ui.HallOfFameMenu;
import wiki.creeper.harbor.season.ui.RankingMenu;
import wiki.creeper.harbor.season.ui.TitleMenu;

/** Player commands: /시즌, /랭킹, /명예의전당, /칭호 (docs 20 11.5). */
final class SeasonPlayerCommands {

    private static final String PERM_PLAYER = "harbor.season";

    private final HarborApi api;
    private final SeasonContentView content;
    private final SeasonClockManager clock;
    private final RankingManager rankings;
    private final TitleManager titles;
    private final RankingMenu rankingMenu;
    private final HallOfFameMenu hofMenu;
    private final TitleMenu titleMenu;

    SeasonPlayerCommands(
            HarborApi api,
            SeasonContentView content,
            SeasonClockManager clock,
            RankingManager rankings,
            TitleManager titles,
            RankingMenu rankingMenu,
            HallOfFameMenu hofMenu,
            TitleMenu titleMenu) {
        this.api = api;
        this.content = content;
        this.clock = clock;
        this.rankings = rankings;
        this.titles = titles;
        this.rankingMenu = rankingMenu;
        this.hofMenu = hofMenu;
        this.titleMenu = titleMenu;
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("시즌")
                        .requires(src -> src.getSender().hasPermission(PERM_PLAYER))
                        .executes(this::season)
                        .build(),
                "현재 시즌·주차·다음 초기화",
                List.of());
        commands.register(
                Commands.literal("리그")
                        .requires(src -> src.getSender().hasPermission(PERM_PLAYER))
                        .executes(this::league)
                        .build(),
                "시즌 낚시 리그 성적·승급·보상",
                List.of());
        commands.register(
                Commands.literal("랭킹")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission(PERM_PLAYER))
                        .executes(ctx -> ranking(ctx, null, null))
                        .then(
                                boardArgument()
                                        .executes(
                                                ctx ->
                                                        ranking(
                                                                ctx,
                                                                StringArgumentType.getString(
                                                                        ctx, "board"),
                                                                null))
                                        .then(
                                                Commands.argument(
                                                                "league",
                                                                StringArgumentType.greedyString())
                                                        .suggests(
                                                                (c, b) -> {
                                                                    for (League l :
                                                                            rankings.boardDef(
                                                                                            StringArgumentType
                                                                                                    .getString(
                                                                                                            c,
                                                                                                            "board"))
                                                                                    .map(
                                                                                            RankingBoardDef
                                                                                                    ::leagues)
                                                                                    .orElse(
                                                                                            List
                                                                                                    .of())) {
                                                                        b.suggest(l.label);
                                                                        b.suggest(l.key());
                                                                    }
                                                                    return b.buildFuture();
                                                                })
                                                        .executes(
                                                                ctx ->
                                                                        ranking(
                                                                                ctx,
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "board"),
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                ctx,
                                                                                                "league")))))
                        .build(),
                "랭킹",
                List.of());
        commands.register(
                Commands.literal("명예의전당")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission(PERM_PLAYER))
                        .executes(ctx -> hallOfFame(ctx, 0))
                        .then(Commands.literal("베타").executes(ctx -> hallOfFame(ctx, 1)))
                        .then(
                                Commands.argument("season", IntegerArgumentType.integer(1, 1000))
                                        .executes(
                                                ctx ->
                                                        hallOfFame(
                                                                ctx,
                                                                SeasonNames.storageId(
                                                                        IntegerArgumentType
                                                                                .getInteger(
                                                                                        ctx,
                                                                                        "season")))))
                        .build(),
                "명예의 전당",
                List.of());
        commands.register(
                Commands.literal("칭호")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission(PERM_PLAYER))
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) {
                                        titleMenu.open(p, 0);
                                    }
                                    return Command.SINGLE_SUCCESS;
                                })
                        .then(Commands.literal("목록").executes(this::titleList))
                        .then(
                                Commands.literal("장착")
                                        .then(ownedTitleArgument().executes(this::titleEquip)))
                        .then(
                                Commands.literal("해제")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player p) {
                                                        titles.equip(p.getUniqueId(), null);
                                                        api.messages()
                                                                .send(p, "season.title.unequipped");
                                                    }
                                                    return Command.SINGLE_SUCCESS;
                                                }))
                        .build(),
                "칭호",
                List.of());
    }

    private int season(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        int week = clock.week();
        api.messages()
                .send(
                        sender,
                        "season.info.header",
                        Placeholder.unparsed("name", clock.displayName()));
        api.messages()
                .send(
                        sender,
                        week == 0
                                ? "season.info.before_start"
                                : clock.extended()
                                        ? "season.info.week_extended"
                                        : "season.info.week",
                        Placeholder.unparsed("week", String.valueOf(week)),
                        Placeholder.unparsed("weeks", String.valueOf(clock.weeks())),
                        Placeholder.unparsed(
                                "start",
                                Formats.date(clock.weekStart(1).toInstant(), api.infra().zone())),
                        Placeholder.unparsed(
                                "end",
                                Formats.date(clock.endsAt().toInstant(), api.infra().zone())));
        api.messages()
                .send(
                        sender,
                        "season.info.resets",
                        Placeholder.component("daily", remaining(clock.nextDailyReset())),
                        Placeholder.component("weekly", remaining(clock.nextWeeklyReset())));
        if (week == 0) line(sender, clock.weeks() + "주 진행 · 리그 마감 " + date(clock.endsAt()));
        else if (week <= clock.weeks())
            line(
                    sender,
                    "이번 주차 종료 "
                            + date(clock.weekStart(week + 1))
                            + " · 남은 정규 주차 "
                            + (clock.weeks() - week)
                            + "주");
        line(sender, "리그 " + phase() + " · 정규 기간 종료 시 점수 마감 · 시즌 전환 때 최종 순위 보관");
        line(sender, "전환 시 초기화 · 레벨, 직업, 골드, 물비늘, 시즌 아이템·도감·리그 점수");
        line(sender, "이월 · 메인 퀘스트, 누적 도감, 영구 칭호, 치장품");
        var next =
                content.defs().seasons().stream()
                        .filter(d -> d.season() > clock.current().value())
                        .findFirst();
        line(
                sender,
                next.map(
                                d ->
                                        "다음 "
                                                + d.name()
                                                + " · "
                                                + date(
                                                        d.startsAt(
                                                                api.infra().zone(),
                                                                api.infra().dailyReset()))
                                                + " 예정 · "
                                                + d.weeks()
                                                + "주")
                        .orElse("다음 시즌 일정 미정"));
        link(sender, "/리그", "내 등급과 승급 기준");
        return Command.SINGLE_SUCCESS;
    }

    private String date(ZonedDateTime t) {
        return Formats.date(t.toInstant(), api.infra().zone());
    }

    private String phase() {
        if (clock.state() == SeasonPhase.TRANSITIONING) return "정산 중";
        if (clock.state() == SeasonPhase.ARCHIVED || clock.extended()) return "마감";
        return clock.week() == 0 || clock.state() == SeasonPhase.PLANNED ? "개막 전" : "진행 중";
    }

    private static void line(CommandSender sender, String s) {
        sender.sendMessage(Component.text(s, NamedTextColor.GRAY));
    }

    private static void link(CommandSender sender, String command, String hint) {
        sender.sendMessage(
                Component.text("[" + command + "] ", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand(command))
                        .append(Component.text(hint, NamedTextColor.WHITE)));
    }

    private static Component shortcut(String cmd, String text) {
        return Component.text("[" + text + "] ", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand(cmd));
    }

    private int league(CommandContext<CommandSourceStack> ctx) {
        var sender = ctx.getSource().getSender();
        sender.sendMessage(
                Component.text(clock.displayName() + " · 낚시 리그 " + phase(), NamedTextColor.GOLD));
        line(sender, "토요일 20~21시 주간 낚시 대회 · 물고기를 낚으면 자동 참가");
        line(sender, "1위 100점 · 2~3위 75점 · 4~10위 50점 · 11위 이하 25점");
        line(sender, "공식 대회 정산 후 주차별 최고 성적만 누적 · 동점은 먼저 달성한 순");
        line(sender, "브론즈 0점 · 실버 150점 · 골드 350점 · 시즌 중 강등 없음");
        line(sender, "영구 칭호 · 첫 득점 항구의 도전자 · 실버 물결의 승부사 · 골드 황금 물결의 주인");
        line(sender, "최대어는 포획 당시 등급과 전체에 기록 · 전직 무관");
        if (ctx.getSource().getExecutor() instanceof Player p) {
            var me = rankings.standing(p.getUniqueId());
            var current = me.division();
            var target = current == League.BRONZE ? League.SILVER : League.GOLD;
            sender.sendMessage(
                    Component.text(
                            current.label
                                    + " · "
                                    + me.points()
                                    + "점 · "
                                    + (me.rank() == 0 ? "순위 없음" : "전체 " + me.rank() + "위")
                                    + " · "
                                    + (current == League.GOLD
                                            ? "최고 등급"
                                            : target.label
                                                    + "까지 "
                                                    + (target.threshold - me.points())
                                                    + "점"),
                            NamedTextColor.YELLOW));
            if (me.weeks() > 0)
                line(
                        sender,
                        "참가 "
                                + me.weeks()
                                + "주 · 최근 "
                                + me.latestWeek()
                                + "주차 +"
                                + me.latestPoints()
                                + "점");
        }
        sender.sendMessage(
                shortcut("/랭킹 league", "시즌 순위")
                        .append(shortcut("/랭킹 tournament", "최근 대회"))
                        .append(shortcut("/칭호", "칭호"))
                        .append(shortcut("/시즌", "시즌 일정")));
        return Command.SINGLE_SUCCESS;
    }

    private Component remaining(ZonedDateTime at) {
        Duration d = Duration.between(api.time().now(), at);
        if (d.isNegative()) {
            d = Duration.ZERO;
        }
        return api.messages()
                .get(
                        d.toDays() > 0 ? "season.info.duration_days" : "season.info.duration",
                        Placeholder.unparsed("d", String.valueOf(d.toDays())),
                        Placeholder.unparsed("h", String.valueOf(d.toHoursPart())),
                        Placeholder.unparsed("m", String.valueOf(d.toMinutesPart())));
    }

    private int ranking(
            CommandContext<CommandSourceStack> ctx,
            @Nullable String board,
            @Nullable String league) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        if (board == null) {
            link(p, "/리그", "시즌 낚시 리그 · 승급과 칭호");
            rankingMenu.home(p);
            return Command.SINGLE_SUCCESS;
        }
        List<RankingBoardDef> boards = rankings.boards();
        if (boards.isEmpty()) {
            api.messages().send(p, "season.ranking.no_boards");
            return 0;
        }
        RankingBoardDef def = rankings.boardDef(board).orElse(null);
        if (def == null) {
            api.messages().send(p, "season.ranking.unknown_board");
            return 0;
        }
        League l = league == null ? def.defaultLeague() : League.parse(league.strip()).orElse(null);
        if (l == null || !def.leagues().contains(l)) {
            line(
                    p,
                    "사용 가능한 리그 · "
                            + String.join(
                                    ", ",
                                    def.leagues().stream()
                                            .map(v -> v.label + " (" + v.key() + ")")
                                            .toList()));
            return 0;
        }
        rankingMenu.open(p, def.id(), l, 0);
        return Command.SINGLE_SUCCESS;
    }

    private int hallOfFame(CommandContext<CommandSourceStack> ctx, int season) {
        if (ctx.getSource().getExecutor() instanceof Player p) {
            hofMenu.open(p, season, 0);
        }
        return Command.SINGLE_SUCCESS;
    }

    private int titleList(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        var _ =
                titles.list(p.getUniqueId())
                        .thenAccept(
                                list -> {
                                    api.messages()
                                            .send(
                                                    p,
                                                    "season.title.list_header",
                                                    Placeholder.unparsed(
                                                            "count", String.valueOf(list.size())));
                                    for (OwnedTitle t : list) {
                                        api.messages()
                                                .send(
                                                        p,
                                                        "season.title.list_line",
                                                        Placeholder.component(
                                                                "title", titles.display(t.title())),
                                                        Placeholder.unparsed(
                                                                "season",
                                                                SeasonNames.shortName(
                                                                        api, t.season())),
                                                        Placeholder.unparsed(
                                                                "date",
                                                                Formats.date(
                                                                        t.obtainedAt(),
                                                                        api.infra().zone())));
                                    }
                                });
        return Command.SINGLE_SUCCESS;
    }

    private int titleEquip(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getExecutor() instanceof Player p)) {
            return 0;
        }
        Optional<TitleId> title =
                TitleNames.resolve(
                        StringArgumentType.getString(ctx, "title"),
                        content.titles().values(),
                        id -> titles.has(p.getUniqueId(), id));
        if (title.isPresent() && titles.equip(p.getUniqueId(), title.get())) {
            api.messages()
                    .send(
                            p,
                            "season.title.equipped",
                            Placeholder.component("title", titles.display(title.get())));
            return Command.SINGLE_SUCCESS;
        }
        api.messages().send(p, "season.title.not_owned");
        return 0;
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> boardArgument() {
        return Commands.argument("board", StringArgumentType.word())
                .suggests(
                        (c, b) -> {
                            rankings.boards().forEach(d -> b.suggest(d.id()));
                            return b.buildFuture();
                        });
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> ownedTitleArgument() {
        return Commands.argument("title", StringArgumentType.greedyString())
                .suggests(
                        (c, b) -> {
                            if (c.getSource().getExecutor() instanceof Player p) {
                                for (TitleDef def : content.titles().values()) {
                                    if (titles.has(p.getUniqueId(), def.id())) {
                                        String name = TitleNames.plain(def);
                                        if (name.toLowerCase(java.util.Locale.ROOT)
                                                .startsWith(b.getRemainingLowerCase()))
                                            b.suggest(name);
                                    }
                                }
                            }
                            return b.buildFuture();
                        });
    }
}
