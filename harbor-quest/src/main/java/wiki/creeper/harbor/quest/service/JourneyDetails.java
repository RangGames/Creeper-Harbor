package wiki.creeper.harbor.quest.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.fishing.api.TrapInfo;
import wiki.creeper.harbor.fishing.api.TrapService;
import wiki.creeper.harbor.quest.api.ServerProgressService;
import wiki.creeper.harbor.quest.logic.JourneyRoutes;
import wiki.creeper.harbor.world.api.ChartService;
import wiki.creeper.harbor.world.api.RegionService;
import wiki.creeper.harbor.world.api.ShipService;

/** Live, read-only details for the current player. Only loaded on Play with World enabled. */
final class JourneyDetails {
    private final Journey j;
    private final QuestEngine engine;

    JourneyDetails(Journey j) {
        this.j = j;
        engine = j.engine;
    }

    String region(Player p) {
        return engine.api
                .service(RegionService.class)
                .flatMap(s -> s.current(p.getUniqueId()))
                .map(r -> r.id().name())
                .orElse("harbor");
    }

    void chartHistory(Player p) {
        if (j.has(p, "journey/survey")) return;
        engine.api
                .service(ChartService.class)
                .ifPresent(
                        s -> {
                            if (s.progress(p.getUniqueId()).values().stream()
                                    .anyMatch(it -> it.claimedSteps() > 0 || it.ratio() >= 0.25))
                                Journey.record(engine, p, "survey");
                        });
    }

    void ships(JourneyPage view) {
        Player p = view.player;
        j.history(p);
        view.text("ships");
        engine.api
                .service(ShipService.class)
                .ifPresent(
                        s -> {
                            var ships = s.ships(p.getUniqueId());
                            if (ships.isEmpty()) {
                                view.text("rowboat");
                                view.link(
                                        view.ui("rowboat"),
                                        j.line("rowboat"),
                                        "길 lesson_1_07_wood");
                            }
                            for (var ship : ships) {
                                view.text(
                                        "hull",
                                        ship.name(),
                                        ship.durability(),
                                        ship.maxDurability());
                            }
                            if (ships.stream()
                                    .anyMatch(ship -> !ship.type().name().equals("rowboat")))
                                view.text(j.has(p, "journey/cargo") ? "cargo_done" : "cargo");
                        });
        engine.api
                .service(ChartService.class)
                .flatMap(s -> s.progress(p.getUniqueId(), RegionId.parse("region/" + region(p))))
                .ifPresent(
                        chart ->
                                view.text(
                                        "chart",
                                        chart.visited(),
                                        chart.total(),
                                        (int) Math.floor(chart.ratio() * 100)));
        view.text("trade");
        view.text("travel");
        if (engine.api.modifiers().value(p.getUniqueId(), StatKey.of("feature_hidden_spot")) > 0)
            view.text(j.has(p, "journey/hidden") ? "hidden_done" : "hidden");
        if (j.done(p, "main/ch4_logbook_2")) {
            view.text("ice");
            view.text("ice_craft");
        }
        view.show();
    }

    Component balance(Player p) {
        var hp = engine.api.players().get(p);
        int fee = engine.balance().integer("jobs.advance_cost.2", 15000);
        long gold = hp.balance(Currency.GOLD);
        return j.line(
                hp.jobTier().level() >= 2 ? "promoted" : "wallet",
                gold,
                fee,
                Math.max(0, fee - gold),
                hp.level());
    }

    void career(JourneyPage view) {
        Player p = view.player;
        view.line(balance(p));
        if (engine.api.players().get(p).jobTier().level() >= 2) {
            view.text("specialty");
            view.show();
            return;
        }
        var exam = engine.def(QuestId.parse("quest/job/second_advance")).orElse(null);
        if (exam != null) {
            var plan = new DeliverCheck(engine).plan(p, exam);
            var progress =
                    engine.active(p.getUniqueId()).stream()
                            .filter(v -> v.quest().equals(exam.id()))
                            .findFirst();
            for (var o : exam.objectives()) {
                if (o.type().equals("deliver")) {
                    int missing = plan.missing().getOrDefault(o.key(), 0);
                    view.text("rock", o.count() - missing, o.count(), missing);
                } else {
                    view.text(
                            "exam",
                            engine.objectiveText(p, exam, o),
                            progress.map(v -> v.progress().getOrDefault(o.key(), 0)).orElse(0),
                            o.count());
                }
            }
        }
        view.text("reserve");
        int count = 0;
        long income = 0;
        for (String name : JourneyRoutes.INCOME) {
            var d = engine.def(QuestId.parse("quest/region/" + name)).orElse(null);
            if (d == null || !JourneyBook.action(j.book.state(p, d))) continue;
            income += d.rewards().gold();
            if (++count <= 3) j.book.row(view, d);
        }
        view.text("income", count, income);
        view.link(view.ui("third"), j.line("income", count, income), "3장");
        view.text("earn");
        view.show();
    }

    private void recordTraps(Player p, List<TrapInfo> traps) {
        if (!traps.isEmpty()) Journey.record(engine, p, "placed");
        if (traps.stream().anyMatch(t -> t.bait() > 0)) Journey.record(engine, p, "baited");
    }

    /** Login checks and quest acceptance must never interrupt the current activity. */
    void notifyTraps(Player p, boolean login) {
        engine.api
                .service(TrapService.class)
                .ifPresent(
                        service -> {
                            var _ =
                                    service.traps(p.getUniqueId())
                                            .thenAcceptAsync(
                                                    list -> {
                                                        if (!j.ready(p)) return;
                                                        recordTraps(p, list);
                                                        if (j.quiet(p)) return;
                                                        if (!login) {
                                                            j.link(p, "trap", "통발");
                                                            return;
                                                        }
                                                        int n =
                                                                list.stream()
                                                                        .mapToInt(TrapInfo::stored)
                                                                        .sum();
                                                        if (n > 0) j.link(p, "ripe", "통발", n);
                                                        else if (list.stream()
                                                                .anyMatch(t -> t.bait() == 0))
                                                            j.link(p, "refill", "통발");
                                                        else if (list.stream()
                                                                .anyMatch(
                                                                        t -> {
                                                                            var at =
                                                                                    t.nextCycleAt();
                                                                            return at != null
                                                                                    && !at.isAfter(
                                                                                            Instant
                                                                                                    .now());
                                                                        })) j.link(p, "due", "통발");
                                                    },
                                                    engine.tasks.main());
                        });
    }

    void traps(JourneyPage view) {
        Player p = view.player;
        view.text("trap");
        var service = engine.api.service(TrapService.class);
        if (service.isEmpty()) {
            view.line(view.ui("unavailable"));
            view.show();
            return;
        }
        view.load(
                service.get().traps(p.getUniqueId()),
                list -> {
                    recordTraps(p, list);
                    if (list.isEmpty()) view.text("empty_trap");
                    for (var t : list) {
                        var next = t.nextCycleAt();
                        String when =
                                next == null
                                        ? "—"
                                        : String.valueOf(
                                                Math.max(
                                                        0,
                                                        Math.ceilDiv(
                                                                next.getEpochSecond()
                                                                        - Instant.now()
                                                                                .getEpochSecond(),
                                                                60L)));
                        view.text("basket", t.x(), t.z(), t.bait(), t.stored(), when);
                    }
                });
    }

    void boss(JourneyPage view, boolean lava) {
        Player p = view.player;
        if (!j.done(p, lava ? "main/ch4_powder_depot" : "main/ch3_reverse_chart")
                && (lava || !j.done(p, "main/ch3_first_fish_rite"))) {
            view.text(lava ? "flame_wait" : "wreck_wait");
            view.show();
            return;
        }
        view.text(lava ? "flame" : "wreck");
        view.text("lure");
        view.text(
                j.has(p, lava ? "boss_clear/flame_king_carp" : "boss_clear/wreck_moray")
                        ? "won"
                        : "unwon");
        Journey.record(engine, p, lava ? "flame" : "wreck");
        view.text("report");
        view.link(
                view.ui("report"), j.line("report"), lava ? "길 journey_flame" : "길 journey_wreck");
        view.show();
    }

    private static String ocean(String label) {
        return switch (label) {
            case "늪", "늪지" -> "swamp";
            case "산호" -> "coral_isles";
            case "용암" -> "lava_lake";
            case "항구" -> "harbor";
            default -> "";
        };
    }

    void collection(JourneyPage view, String label, String pageArg) {
        Player p = view.player;
        String id = ocean(label);
        if (id.isEmpty()) {
            id = region(p);
            label =
                    switch (id) {
                        case "swamp" -> "늪지";
                        case "coral_isles" -> "산호";
                        case "lava_lake" -> "용암";
                        default -> "항구";
                    };
            id = ocean(label);
        }
        var area = RegionId.parse("region/" + id);
        var all =
                engine.snapshot().all(FishDef.TYPE).values().stream()
                        .filter(
                                f ->
                                        f.region().equals(area)
                                                && f.grade() != Grade.MYTHIC
                                                && f.season() <= engine.season())
                        .toList();
        var missing =
                all.stream()
                        .filter(
                                f ->
                                        !engine.deps
                                                .collection()
                                                .isRegistered(
                                                        p.getUniqueId(),
                                                        f.id(),
                                                        CollectionScope.SEASON))
                        .sorted(Comparator.comparing(FishDef::grade).thenComparingInt(FishDef::no))
                        .toList();
        int got = all.size() - missing.size();
        int pages = Math.max(1, Math.ceilDiv(missing.size(), 4));
        int page = JourneyRoutes.page(pageArg, pages);
        view.text("waters");
        view.text("species", label, got, all.size(), page, pages);
        if (id.equals("lava_lake")) {
            view.text("powder", Math.max(0, Math.ceilDiv(all.size(), 5) - got));
            view.text("heatproof");
        }
        if (id.equals("harbor"))
            view.text("harbor_goal", Math.max(0, Math.ceilDiv(all.size(), 2) - got));
        if (missing.isEmpty()) view.text("full");
        for (var f : missing.stream().skip((long) (page - 1) * 4).limit(4).toList()) {
            if (f.grade() == Grade.LEGENDARY || f.unlockFlag() != null || !f.extra().isEmpty()) {
                view.text("mystery", f.no());
                continue;
            }
            var conditions = new ArrayList<String>();
            for (var list : List.of(f.area(), f.time(), f.weather(), f.moon())) {
                if (!list.isEmpty())
                    conditions.add(
                            String.join(
                                    "·",
                                    list.stream()
                                            .map(k -> QuestEngine.plain(j.line("water." + k)))
                                            .toList()));
            }
            for (var bait : f.bait())
                engine.snapshot()
                        .get(ItemDef.TYPE, bait.id())
                        .ifPresent(v -> conditions.add(v.name()));
            if (f.jobTierMin() > 0)
                conditions.add(QuestEngine.plain(j.line("tier", f.jobTierMin())));
            if (conditions.isEmpty()) conditions.add(QuestEngine.plain(j.line("any")));
            view.text("fish", f.no(), f.name(), String.join(" / ", conditions));
        }
        view.pages("도감 " + label, page, pages);
        view.show();
    }

    void topic(JourneyPage view, String topic) {
        Player p = view.player;
        switch (topic) {
            case "생활" -> {
                view.text("tools");
                view.text("forging");
                view.text("workbench");
                view.text("dish");
                view.text("treasure");
                view.text("events");
                if (!j.done(p, "region/lesson_1_05_fire"))
                    view.link(view.ui("prerequisite"), j.line("prereq"), "길 lesson_1_05_fire");
                else view.link(view.ui("kitchen"), j.line("kitchen"), "길 lesson_3_13_dish");
                for (var entry : engine.open(engine.api.players().get(p))) {
                    var d = entry.getKey();
                    if (!QuestEngine.hasDeliver(d)) continue;
                    var plan = new DeliverCheck(engine).plan(p, d);
                    for (var o : d.objectives())
                        if (o.type().equals("deliver"))
                            view.text(
                                    "keep",
                                    engine.targetName(p, d, o),
                                    o.count(),
                                    plan.missing().getOrDefault(o.key(), 0));
                }
            }
            case "교류" -> {
                view.text("letter");
                view.text("dock");
                view.text("fleets");
                view.text("gifts");
            }
            case "항구" -> {
                view.text("jobs");
                view.text("board");
                view.text("seasons");
                board(view);
                return;
            }
            case "기록" -> {
                var a = engine.deps.aquarium().status();
                view.text("tank", a.stage(), a.species(), a.donatable());
                view.text("donate");
                view.text("showcase");
                view.text("memory");
                view.text("seasons");
                var service = engine.api.service(ServerProgressService.class);
                if (service.isPresent()) {
                    view.load(
                            service.get().climaxStatus(),
                            status ->
                                    view.text(
                                            "global",
                                            rate(status.donationRate()),
                                            rate(status.requiredRate()),
                                            status.clears(),
                                            status.requiredClears(),
                                            status.activePlayers()));
                    return;
                }
            }
            case "빙해" -> {
                view.text("ice");
                view.text("ice_craft");
                view.text("deep");
                view.text("last");
                view.text("future");
            }
            default -> {}
        }
        view.show();
    }

    private void board(JourneyPage view) {
        Player p = view.player;
        view.load(
                engine.drawBoard(p, "daily"),
                result -> {
                    if (result.isEmpty()) return;
                    var b = result.get();
                    if (b.remainingPicks() <= 0) {
                        view.text("chosen");
                        return;
                    }
                    String region = "region/" + region(p);
                    b.offers().stream()
                            .map(engine::def)
                            .flatMap(Optional::stream)
                            .filter(
                                    d ->
                                            j.book.state(p, d)
                                                    == wiki.creeper.harbor.quest.api.QuestState
                                                            .AVAILABLE)
                            .min(
                                    Comparator.comparingInt(
                                            d ->
                                                    d.objectives().stream()
                                                                    .anyMatch(
                                                                            o ->
                                                                                    o.target()
                                                                                            .raw()
                                                                                            .contains(
                                                                                                    region))
                                                            ? 0
                                                            : 1))
                            .ifPresent(d -> view.text("daily", d.name(), b.remainingPicks()));
                });
    }

    private static String rate(double value) {
        return String.format(Locale.ROOT, "%.1f", 100 * value);
    }
}
