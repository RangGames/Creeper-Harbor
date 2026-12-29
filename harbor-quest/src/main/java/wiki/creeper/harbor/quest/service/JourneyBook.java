package wiki.creeper.harbor.quest.service;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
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

    void row(JourneyPage view, QuestDef d) {
        Player p = view.player;
        QuestState state = state(p, d);
        String key =
                state == QuestState.READY
                        ? "ready"
                        : state == QuestState.ACTIVE
                                ? "active"
                                : practiced(p, d) ? "verified" : "offer";
        Component label =
                engine.api
                        .messages()
                        .get("journey_ui.row." + key, Placeholder.unparsed("name", d.name()));
        Component tip = j.line("row." + key, npc(p, d), d.name(), d.rewards().gold());
        if (name(d).startsWith("journey_")) {
            for (var o : d.objectives()) {
                tip =
                        tip.appendNewline()
                                .append(
                                        j.line(
                                                j.has(p, o.target().raw()) ? "checked" : "todo",
                                                engine.objectiveText(p, d, o)));
            }
        }
        view.link(label, tip, "길 " + name(d));
    }

    void guide(JourneyPage view, String key) {
        Player p = view.player;
        QuestDef d = find(key).orElse(null);
        if (d == null) {
            j.open(p, view.route.back());
            return;
        }
        var a = engine.avail(engine.api.players().get(p), d);
        if (a.state() == QuestState.LOCKED) {
            if (key.equals("lesson_3_13_dish") && !j.done(p, "region/lesson_1_05_fire")) {
                view.text("prereq");
                view.link(view.ui("prerequisite"), j.line("prereq"), "길 lesson_1_05_fire");
                view.show();
            } else engine.explainLocked(p, d, a);
            return;
        }
        if (a.state() == QuestState.COMPLETED) {
            view.text("finished", d.name());
            view.link(view.ui("remaining"), j.line("journal"), "남은");
            view.show();
            return;
        }
        if (!action(a.state())) return;
        if (view.route.trail().isEmpty() && name(d).startsWith("journey_")) {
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

    void home(JourneyPage view) {
        Player p = view.player;
        j.history(p);
        var nearby = nearOffer(p, j.details.region(p));
        view.line(
                nearby.map(d -> j.line("local", npc(p, d), d.name()))
                        .orElseGet(() -> j.line("journal")));
        var rows = candidates();
        for (int i = 1; i <= 4; i++) {
            int n = i;
            var all = rows.stream().filter(d -> JourneyRoutes.chapter(name(d)) == n).toList();
            long finished = all.stream().filter(d -> state(p, d) == QuestState.COMPLETED).count();
            var progress = j.line("chapter", n, finished, all.size());
            view.link(progress, progress, i + "장");
        }
        view.text("menu");
        nearby.ifPresent(
                d ->
                        view.link(
                                view.ui("nearby"),
                                j.line("local", npc(p, d), d.name()),
                                "길 " + name(d)));
        view.link(view.ui("index"), view.ui("index_tip"), "안내");
        if (j.done(p, "main/ch3_coral_invite")
                && engine.api.players().get(p).jobTier().level() < 2) {
            var balance = j.details.balance(p);
            view.line(balance);
            view.link(view.ui("career"), balance, "전직");
        }
        view.show(j.line("title"), 2);
    }

    void more(JourneyPage view) {
        view.line(view.ui("index_tip"));
        for (String key : List.of("menu2", "menu3", "menu4")) view.text(key);
        if (j.done(view.player, "main/ch4_logbook_2")) view.text("after");
        view.show(view.ui("index"), 2);
    }

    private List<String> suggestions(Player p, String group) {
        return switch (group) {
            case "1장" -> List.of("bay_people");
            case "2장" -> List.of("swamp_people");
            case "3장" -> List.of("coral_people");
            case "4장" -> List.of("tours");
            case "남은" -> {
                var keys = new java.util.ArrayList<String>();
                if (j.done(p, "main/ch4_logbook_2")) keys.add("after");
                if (j.done(p, "main/ch4_fire_ship_rumor")) keys.add("tours");
                yield keys;
            }
            default -> List.of();
        };
    }

    void suggestions(JourneyPage view, String group) {
        for (var key : suggestions(view.player, group)) view.text(key);
        view.show(view.ui("suggestions"), 2);
    }

    void list(JourneyPage view, String group, String raw) {
        Player p = view.player;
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
        view.text(
                "summary",
                group,
                completed,
                rows.size(),
                choices.size(),
                rows.size() - completed - choices.size());
        if (choices.isEmpty()) view.text(completed == rows.size() ? "all" : "locked");
        else view.line(view.ui("select"));
        choices.stream().skip((long) (page - 1) * SIZE).limit(SIZE).forEach(d -> row(view, d));
        view.pages(group, page, pages);
        if (group.equals("3장") && !j.done(p, "region/lesson_1_05_fire"))
            view.link(view.ui("prerequisite"), j.line("prereq"), "길 lesson_1_05_fire");
        if (!suggestions(p, group).isEmpty())
            view.link(view.ui("suggestions"), view.ui("suggestions_tip"), "추천 " + group);
        view.show();
    }
}
