package wiki.creeper.harbor.season.command;

import static wiki.creeper.harbor.season.command.SeasonPlayerCommands.PERM_PLAYER;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.SeasonContentView;
import wiki.creeper.harbor.season.api.*;
import wiki.creeper.harbor.season.content.RankingBoardDef;
import wiki.creeper.harbor.season.ranking.SeasonLeague;
import wiki.creeper.harbor.season.ui.Formats;

/** Read the same in-memory schedule and standings for both players and console senders. */
record SeasonDialogs(HarborApi api, SeasonContentView content, SeasonClock clock) {
    private static final int PER_PAGE = 8;

    private Component text(String key, TagResolver... args) {
        return api.messages().get("season.dialog." + key, args);
    }

    private static TagResolver value(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    private DialogMenu menu(Player player) {
        return new DialogMenu(api, player, PERM_PLAYER).guide(GuideTopic.SEASON);
    }

    private void link(DialogMenu menu, Player p, String key, String command) {
        menu.add(text(key), () -> p.performCommand(command));
    }

    private String date(ZonedDateTime time) {
        return Formats.date(time.toInstant(), api.infra().zone());
    }

    private Component remaining(ZonedDateTime at) {
        Duration d = Duration.between(api.time().now(), at);
        if (d.isNegative()) d = Duration.ZERO;
        return api.messages()
                .get(
                        d.toDays() > 0 ? "season.info.duration_days" : "season.info.duration",
                        value("d", d.toDays()),
                        value("h", d.toHoursPart()),
                        value("m", d.toMinutesPart()));
    }

    static String phase(SeasonPhase state, int week, int weeks) {
        if (state == SeasonPhase.TRANSITIONING) return "settling";
        if (state == SeasonPhase.ARCHIVED || week > weeks) return "closed";
        return week == 0 || state == SeasonPhase.PLANNED ? "planned" : "running";
    }

    private TagResolver phase() {
        return Placeholder.component(
                "phase", text(phase(clock.state(), clock.week(), clock.weeks())));
    }

    void season(CommandSender sender) {
        var title = api.messages().get("season.info.header", value("name", clock.displayName()));
        var rows = new ArrayList<Component>();
        int week = clock.week();
        rows.add(
                api.messages()
                        .get(
                                week == 0
                                        ? "season.info.before_start"
                                        : clock.extended()
                                                ? "season.info.week_extended"
                                                : "season.info.week",
                                value("week", week),
                                value("weeks", clock.weeks()),
                                value("start", date(clock.weekStart(1))),
                                value("end", date(clock.endsAt()))));
        rows.add(
                api.messages()
                        .get(
                                "season.info.resets",
                                Placeholder.component("daily", remaining(clock.nextDailyReset())),
                                Placeholder.component(
                                        "weekly", remaining(clock.nextWeeklyReset()))));
        if (week == 0)
            rows.add(
                    text(
                            "length",
                            value("weeks", clock.weeks()),
                            value("end", date(clock.endsAt()))));
        else if (week <= clock.weeks())
            rows.add(
                    text(
                            "week_end",
                            value("end", date(clock.weekStart(week + 1))),
                            value("left", clock.weeks() - week)));
        rows.add(Component.empty());
        rows.add(text("phase", phase()));
        rows.add(
                content.defs().seasons().stream()
                        .filter(d -> d.season() > clock.current().value())
                        .findFirst()
                        .map(
                                d ->
                                        text(
                                                "next",
                                                value("name", d.name()),
                                                value(
                                                        "start",
                                                        date(
                                                                d.startsAt(
                                                                        api.infra().zone(),
                                                                        api.infra().dailyReset()))),
                                                value("weeks", d.weeks())))
                        .orElseGet(() -> text("tbd")));
        var change = List.of(text("reset"), Component.empty(), text("carry"));
        if (!(sender instanceof Player p)) {
            sender.sendMessage(title);
            rows.forEach(sender::sendMessage);
            change.forEach(sender::sendMessage);
            return;
        }
        var menu = menu(p);
        link(menu, p, "league", "리그");
        menu.add(
                text("transition"),
                () -> {
                    var next = menu(p);
                    link(next, p, "schedule", "시즌");
                    link(next, p, "league", "리그");
                    next.show(text("transition"), change, 2);
                });
        link(menu, p, "rank", "랭킹");
        link(menu, p, "hall", "명예의전당");
        link(menu, p, "titles", "칭호");
        link(menu, p, "refresh", "시즌");
        menu.show(title, rows, 2);
    }

    private List<Component> standings(SeasonLeague.Standing me) {
        var current = me.division();
        var target = current == League.BRONZE ? League.SILVER : League.GOLD;
        var rows = new ArrayList<Component>();
        rows.add(
                text(
                        "score",
                        value("league", current.label),
                        value("points", me.points()),
                        Placeholder.component(
                                "rank",
                                me.rank() == 0
                                        ? text("unranked")
                                        : text("place", value("place", me.rank())))));
        rows.add(
                current == League.GOLD
                        ? text("highest")
                        : text(
                                "promotion",
                                value("next", target.label),
                                value("left", target.threshold - me.points())));
        if (me.weeks() > 0)
            rows.add(
                    text(
                            "participation",
                            value("weeks", me.weeks()),
                            value("week", me.latestWeek()),
                            value("points", me.latestPoints())));
        return rows;
    }

    void league(CommandSender sender, SeasonLeague.@Nullable Standing me) {
        Component title = text("header", value("name", clock.displayName()), phase());
        var rows = new ArrayList<Component>();
        if (me != null) rows.addAll(standings(me));
        if (!rows.isEmpty()) rows.add(Component.empty());
        rows.add(text("competition"));
        rows.add(text("settlement"));
        List<Component> rules =
                List.of(
                        text(
                                "scores",
                                value("first", SeasonLeague.points(1)),
                                value("topthree", SeasonLeague.points(3)),
                                value("topten", SeasonLeague.points(10)),
                                value("others", SeasonLeague.points(11))),
                        Component.empty(),
                        text(
                                "tiers",
                                value("bronze", League.BRONZE.threshold),
                                value("silver", League.SILVER.threshold),
                                value("gold", League.GOLD.threshold)),
                        Component.empty(),
                        text("rewards"),
                        Component.empty(),
                        text("records"));
        if (!(sender instanceof Player p)) {
            sender.sendMessage(title);
            rows.forEach(sender::sendMessage);
            rules.forEach(sender::sendMessage);
            return;
        }
        var menu = menu(p);
        link(menu, p, "standings", "랭킹 league");
        link(menu, p, "tournament", "랭킹 tournament");
        menu.add(
                text("rules"),
                () -> {
                    var next = menu(p);
                    link(next, p, "league", "리그");
                    link(next, p, "titles", "칭호");
                    next.show(text("rules"), rules, 2);
                });
        link(menu, p, "titles", "칭호");
        link(menu, p, "schedule", "시즌");
        link(menu, p, "refresh", "리그");
        menu.show(title, rows, 2);
    }

    void chooseLeague(Player p, RankingBoardDef def) {
        var menu = menu(p);
        for (League league : def.leagues()) {
            menu.add(
                    api.messages().get("season.league." + league.key()),
                    () -> p.performCommand("랭킹 " + def.id() + " " + league.key()));
        }
        link(menu, p, "rank", "랭킹");
        menu.show(text("choose"), List.of(api.messages().get("season.ranking.league_hint")), 2);
    }

    void titles(Player p, List<OwnedTitle> list, TitleService titles, int page) {
        var menu = menu(p);
        List<Component> rows = new ArrayList<>();
        for (int i = page * PER_PAGE; i < Math.min((page + 1) * PER_PAGE, list.size()); i++) {
            var owned = list.get(i);
            rows.add(
                    api.messages()
                            .get(
                                    "season.title.list_line",
                                    Placeholder.component("title", titles.display(owned.title())),
                                    value("season", SeasonNames.shortName(api, owned.season())),
                                    value(
                                            "date",
                                            Formats.date(owned.obtainedAt(), api.infra().zone()))));
        }
        if (list.isEmpty()) rows.add(text("empty"));
        if (page > 0)
            menu.add(
                    api.messages().get("season.menu.previous"),
                    () -> titles(p, list, titles, page - 1));
        if ((page + 1) * PER_PAGE < list.size())
            menu.add(
                    api.messages().get("season.menu.next"),
                    () -> titles(p, list, titles, page + 1));
        link(menu, p, "titles", "칭호");
        link(menu, p, "schedule", "시즌");
        menu.show(
                api.messages().get("season.title.list_header", value("count", list.size())),
                rows,
                2);
    }
}
