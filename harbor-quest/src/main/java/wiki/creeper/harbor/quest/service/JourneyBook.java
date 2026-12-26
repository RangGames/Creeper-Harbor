package wiki.creeper.harbor.quest.service;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.logic.JourneyRoutes;

final class JourneyBook {
    private static final int SIZE = 6;
    private static final String PREFIX = "quest/region/";
    private final Journey j;
    private final QuestEngine engine;

    JourneyBook(Journey j) {
        this.j = j;
        engine = j.engine;
    }

    private static String name(QuestDef d) {
        return d.id().id().name();
    }

    private static boolean eligible(QuestDef d) {
        return !d.lobby()
                && d.type() == QuestType.REGION
                && JourneyRoutes.chapter(name(d)) > 0
                && d.startNpc() != null;
    }

    private Optional<QuestDef> find(String key) {
        if (!key.matches("[a-z0-9_]{1,64}") || JourneyRoutes.chapter(key) == 0)
            return Optional.empty();
        return engine.def(QuestId.parse(PREFIX + key)).filter(JourneyBook::eligible);
    }

    QuestState state(Player p, QuestDef d) {
        return engine.avail(engine.api.players().get(p), d).state();
    }

    static boolean action(QuestState s) {
        return s == QuestState.AVAILABLE || s == QuestState.ACTIVE || s == QuestState.READY;
    }

    private boolean practiced(Player p, QuestDef d) {
        return name(d).startsWith("journey_")
                && d.objectives().stream().allMatch(o -> j.has(p, o.target().raw()));
    }

    private String npc(Player p, QuestDef d) {
        var n = d.startNpc();
        return n == null ? "" : QuestEngine.plain(engine.deps.npcs().displayName(p, n));
    }

    private int rank(Player p, QuestDef d, int chapter) {
        QuestState state = state(p, d);
        if (state == QuestState.READY) return 0;
        int n = JourneyRoutes.chapter(name(d));
        int place = n == chapter ? 0 : 10;
        if (practiced(p, d)) return place + 1;
        if (state == QuestState.ACTIVE) return place + 2;
        if (name(d).startsWith("journey_")) return place + 3;
        if (name(d).endsWith("_intro")) return place + 4;
        if (QuestLines.tale(d)) return place + 5;
        return place + 6;
    }

    void row(Player p, QuestDef d) {
        QuestState state = state(p, d);
        String key =
                state == QuestState.READY
                        ? "ready"
                        : state == QuestState.ACTIVE
                                ? "active"
                                : practiced(p, d) ? "verified" : "offer";
        j.link(p, "row." + key, "길 " + name(d), npc(p, d), d.name(), d.rewards().gold());
    }

    void guide(Player p, String key) {
        QuestDef d = find(key).orElse(null);
        if (d == null) {
            home(p);
            return;
        }
        var a = engine.avail(engine.api.players().get(p), d);
        if (a.state() == QuestState.LOCKED) {
            if (key.equals("lesson_3_13_dish") && !j.done(p, "region/lesson_1_05_fire")) {
                j.link(p, "prereq", "길 lesson_1_05_fire");
            } else engine.explainLocked(p, d, a);
            return;
        }
        if (a.state() == QuestState.COMPLETED) {
            j.link(p, "finished", "남은", d.name());
            return;
        }
        if (!action(a.state())) return;
        if (name(d).startsWith("journey_")) {
            for (var o : d.objectives()) {
                j.send(
                        p,
                        j.has(p, o.target().raw()) ? "checked" : "todo",
                        engine.objectiveText(p, d, o));
            }
        }
        if (a.state() == QuestState.AVAILABLE) engine.guideOffer(p, d);
        else engine.track(p, d.id());
    }

    private Optional<QuestDef> nearOffer(Player p, String area) {
        return JourneyRoutes.stops(area).stream()
                .map(this::find)
                .flatMap(Optional::stream)
                .filter(d -> state(p, d) == QuestState.AVAILABLE)
                .filter(
                        d -> {
                            var n = d.startNpc();
                            return n != null
                                    && engine.deps
                                            .npcs()
                                            .location(n)
                                            .filter(loc -> p.getWorld().equals(loc.getWorld()))
                                            .isPresent();
                        })
                .findFirst();
    }

    void near(Player p, String area) {
        nearOffer(p, area)
                .ifPresentOrElse(
                        d -> j.link(p, "local", "길 " + name(d), npc(p, d), d.name()),
                        () -> j.link(p, "nearby", "주민"));
    }

    private int current(Player p) {
        return switch (j.details.region(p)) {
            case "swamp" -> 2;
            case "coral_isles" -> 3;
            case "lava_lake" -> 4;
            default -> 1;
        };
    }

    private List<QuestDef> candidates() {
        return engine.defs().stream()
                .filter(JourneyBook::eligible)
                .filter(engine::runsHere)
                .toList();
    }

    void home(Player p) {
        j.history(p);
        j.send(p, "title");
        near(p, j.details.region(p));
        var rows = candidates();
        var chapters = net.kyori.adventure.text.Component.empty();
        for (int i = 1; i <= 4; i++) {
            int n = i;
            var all = rows.stream().filter(d -> JourneyRoutes.chapter(name(d)) == n).toList();
            long finished = all.stream().filter(d -> state(p, d) == QuestState.COMPLETED).count();
            chapters =
                    chapters.append(
                            j.line("chapter", n, finished, all.size())
                                    .clickEvent(ClickEvent.runCommand("/여정 " + i + "장")));
        }
        p.sendMessage(chapters);
        j.send(p, "menu");
        j.send(p, "menu2");
        j.send(p, "menu3");
        j.send(p, "menu4");
        if (j.done(p, "main/ch3_coral_invite") && engine.api.players().get(p).jobTier().level() < 2)
            j.details.balance(p);
        if (j.done(p, "main/ch4_logbook_2")) j.send(p, "after");
    }

    void list(Player p, String group, String raw) {
        var rows =
                candidates().stream()
                        .filter(
                                d ->
                                        switch (group) {
                                            case "실습" -> name(d).startsWith("journey_");
                                            case "주민" ->
                                                    QuestLines.tale(d)
                                                            || name(d).endsWith("_intro");
                                            case "남은" -> true;
                                            default ->
                                                    JourneyRoutes.chapter(name(d))
                                                            == Character.digit(group.charAt(0), 10);
                                        })
                        .toList();
        int here = current(p);
        var choices =
                rows.stream()
                        .filter(d -> action(state(p, d)))
                        .sorted(
                                Comparator.comparingInt((QuestDef d) -> rank(p, d, here))
                                        .thenComparing(JourneyBook::name))
                        .toList();
        int pages = Math.max(1, Math.ceilDiv(choices.size(), SIZE));
        int page = JourneyRoutes.page(raw, pages);
        long completed = rows.stream().filter(d -> state(p, d) == QuestState.COMPLETED).count();
        j.send(
                p,
                "summary",
                group,
                completed,
                rows.size(),
                choices.size(),
                rows.size() - completed - choices.size());
        if (group.equals("남은") && j.done(p, "main/ch4_logbook_2")) j.send(p, "after");
        if (group.equals("3장") && !j.done(p, "region/lesson_1_05_fire"))
            j.link(p, "prereq", "길 lesson_1_05_fire");
        if (choices.isEmpty()) j.send(p, completed == rows.size() ? "all" : "locked");
        choices.stream().skip((long) (page - 1) * SIZE).limit(SIZE).forEach(d -> row(p, d));
        var nav = j.line("back").clickEvent(ClickEvent.runCommand("/여정"));
        if (page > 1)
            nav =
                    nav.append(
                            j.line("prev")
                                    .clickEvent(
                                            ClickEvent.runCommand(
                                                    "/여정 " + group + " " + (page - 1))));
        nav = nav.append(j.line("page", page, pages));
        if (page < pages)
            nav =
                    nav.append(
                            j.line("next")
                                    .clickEvent(
                                            ClickEvent.runCommand(
                                                    "/여정 " + group + " " + (page + 1))));
        p.sendMessage(nav);
        if (group.equals("4장") || (group.equals("남은") && j.done(p, "main/ch4_fire_ship_rumor")))
            j.send(p, "tours");
        if (group.equals("1장")) j.send(p, "bay_people");
        if (group.equals("2장")) j.send(p, "swamp_people");
        if (group.equals("3장")) j.send(p, "coral_people");
    }
}
