package wiki.creeper.harbor.quest.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.StatKey;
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

    void ships(Player p) {
        j.history(p);
        j.send(p, "ships");
        engine.api
                .service(ShipService.class)
                .ifPresent(
                        s -> {
                            var ships = s.ships(p.getUniqueId());
                            if (ships.isEmpty()) j.link(p, "rowboat", "길 lesson_1_07_wood");
                            for (var ship : ships) {
                                j.send(
                                        p,
                                        "hull",
                                        ship.name(),
                                        ship.durability(),
                                        ship.maxDurability());
                            }
                            if (ships.stream()
                                    .anyMatch(ship -> !ship.type().name().equals("rowboat")))
                                j.send(p, j.has(p, "journey/cargo") ? "cargo_done" : "cargo");
                        });
        engine.api
                .service(ChartService.class)
                .flatMap(s -> s.progress(p.getUniqueId(), RegionId.parse("region/" + region(p))))
                .ifPresent(
                        chart ->
                                j.send(
                                        p,
                                        "chart",
                                        chart.visited(),
                                        chart.total(),
                                        (int) Math.floor(chart.ratio() * 100)));
        j.send(p, "trade");
        j.send(p, "travel");
        if (engine.api.modifiers().value(p.getUniqueId(), StatKey.of("feature_hidden_spot")) > 0)
            j.send(p, j.has(p, "journey/hidden") ? "hidden_done" : "hidden");
        if (j.done(p, "main/ch4_logbook_2")) {
            j.send(p, "ice");
            j.send(p, "ice_craft");
        }
    }

    void balance(Player p) {
        var hp = engine.api.players().get(p);
        int fee = engine.balance().integer("jobs.advance_cost.2", 15000);
        long gold = hp.balance(Currency.GOLD);
        j.link(
                p,
                hp.jobTier().level() >= 2 ? "promoted" : "wallet",
                "전직",
                gold,
                fee,
                Math.max(0, fee - gold),
                hp.level());
    }

    void career(Player p) {
        balance(p);
        if (engine.api.players().get(p).jobTier().level() >= 2) {
            j.send(p, "specialty");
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
                    j.send(p, "rock", o.count() - missing, o.count(), missing);
                } else {
                    j.send(
                            p,
                            "exam",
                            engine.objectiveText(p, exam, o),
                            progress.map(v -> v.progress().getOrDefault(o.key(), 0)).orElse(0),
                            o.count());
                }
            }
        }
        j.send(p, "reserve");
        int count = 0;
        long income = 0;
        for (String name : JourneyRoutes.INCOME) {
            var d = engine.def(QuestId.parse("quest/region/" + name)).orElse(null);
            if (d == null || !JourneyBook.action(j.book.state(p, d))) continue;
            income += d.rewards().gold();
            if (++count <= 3) j.book.row(p, d);
        }
        j.link(p, "income", "3장", count, income);
        j.send(p, "earn");
    }

    void traps(Player p, boolean quiet) {
        if (!quiet) j.send(p, "trap");
        engine.api
                .service(TrapService.class)
                .ifPresent(
                        s -> {
                            var _ =
                                    s.traps(p.getUniqueId())
                                            .thenAcceptAsync(
                                                    list -> {
                                                        if (!j.ready(p)) return;
                                                        if (!list.isEmpty())
                                                            Journey.record(engine, p, "placed");
                                                        if (list.stream()
                                                                .anyMatch(t -> t.bait() > 0))
                                                            Journey.record(engine, p, "baited");
                                                        if (quiet
                                                                && !j.has(
                                                                        p, "settings/journey_quiet")
                                                                && !list.isEmpty()
                                                                && list.stream()
                                                                        .allMatch(
                                                                                t ->
                                                                                        t.stored()
                                                                                                == 0)) {
                                                            if (list.stream()
                                                                    .anyMatch(t -> t.bait() == 0))
                                                                j.link(p, "refill", "통발");
                                                            else if (list.stream()
                                                                    .anyMatch(
                                                                            t -> {
                                                                                var at =
                                                                                        t
                                                                                                .nextCycleAt();
                                                                                return at != null
                                                                                        && !at
                                                                                                .isAfter(
                                                                                                        Instant
                                                                                                                .now());
                                                                            }))
                                                                j.link(p, "due", "통발");
                                                            return;
                                                        }
                                                        if (quiet) {
                                                            int n =
                                                                    list.stream()
                                                                            .mapToInt(
                                                                                    t -> t.stored())
                                                                            .sum();
                                                            if (n > 0
                                                                    && !j.has(
                                                                            p,
                                                                            "settings/journey_quiet"))
                                                                j.link(p, "ripe", "통발", n);
                                                            return;
                                                        }
                                                        if (list.isEmpty()) j.send(p, "empty_trap");
                                                        for (var t : list) {
                                                            var next = t.nextCycleAt();
                                                            String when =
                                                                    next == null
                                                                            ? "—"
                                                                            : String.valueOf(
                                                                                    Math.max(
                                                                                            0,
                                                                                            Math
                                                                                                    .ceilDiv(
                                                                                                            next
                                                                                                                            .getEpochSecond()
                                                                                                                    - Instant
                                                                                                                            .now()
                                                                                                                            .getEpochSecond(),
                                                                                                            60L)));
                                                            j.send(
                                                                    p,
                                                                    "basket",
                                                                    t.x(),
                                                                    t.z(),
                                                                    t.bait(),
                                                                    t.stored(),
                                                                    when);
                                                        }
                                                    },
                                                    engine.tasks.main());
                        });
    }

    void boss(Player p, boolean lava) {
        if (!j.done(p, lava ? "main/ch4_powder_depot" : "main/ch3_reverse_chart")
                && (lava || !j.done(p, "main/ch3_first_fish_rite"))) {
            j.send(p, lava ? "flame_wait" : "wreck_wait");
            return;
        }
        j.send(p, lava ? "flame" : "wreck");
        j.send(p, "lure");
        j.send(
                p,
                j.has(p, lava ? "boss_clear/flame_king_carp" : "boss_clear/wreck_moray")
                        ? "won"
                        : "unwon");
        Journey.record(engine, p, lava ? "flame" : "wreck");
        j.link(p, "report", lava ? "길 journey_flame" : "길 journey_wreck");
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

    void collection(Player p, String label, String pageArg) {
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
        j.send(p, "waters");
        j.send(p, "species", label, got, all.size(), page, pages);
        if (id.equals("lava_lake")) {
            j.send(p, "powder", Math.max(0, Math.ceilDiv(all.size(), 5) - got));
            j.send(p, "heatproof");
        }
        if (id.equals("harbor"))
            j.send(p, "harbor_goal", Math.max(0, Math.ceilDiv(all.size(), 2) - got));
        if (missing.isEmpty()) j.send(p, "full");
        for (var f : missing.stream().skip((long) (page - 1) * 4).limit(4).toList()) {
            if (f.grade() == Grade.LEGENDARY || f.unlockFlag() != null || !f.extra().isEmpty()) {
                j.send(p, "mystery", f.no());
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
            j.send(p, "fish", f.no(), f.name(), String.join(" / ", conditions));
        }
        String cmd = "/여정 도감 " + label + " ";
        var nav = j.line("back").clickEvent(ClickEvent.runCommand("/여정"));
        if (page > 1)
            nav = nav.append(j.line("prev").clickEvent(ClickEvent.runCommand(cmd + (page - 1))));
        if (page < pages)
            nav = nav.append(j.line("next").clickEvent(ClickEvent.runCommand(cmd + (page + 1))));
        p.sendMessage(nav);
    }

    void topic(Player p, String topic) {
        switch (topic) {
            case "생활" -> {
                j.send(p, "tools");
                j.send(p, "forging");
                j.send(p, "workbench");
                j.send(p, "dish");
                j.send(p, "treasure");
                j.send(p, "events");
                if (!j.done(p, "region/lesson_1_05_fire"))
                    j.link(p, "prereq", "길 lesson_1_05_fire");
                else j.link(p, "kitchen", "길 lesson_3_13_dish");
                for (var entry : engine.open(engine.api.players().get(p))) {
                    var d = entry.getKey();
                    if (!QuestEngine.hasDeliver(d)) continue;
                    var plan = new DeliverCheck(engine).plan(p, d);
                    for (var o : d.objectives())
                        if (o.type().equals("deliver"))
                            j.send(
                                    p,
                                    "keep",
                                    engine.targetName(p, d, o),
                                    o.count(),
                                    plan.missing().getOrDefault(o.key(), 0));
                }
            }
            case "교류" -> {
                j.send(p, "letter");
                j.send(p, "dock");
                j.send(p, "fleets");
                j.send(p, "gifts");
            }
            case "항구" -> {
                j.send(p, "jobs");
                j.send(p, "board");
                j.send(p, "seasons");
                board(p);
            }
            case "기록" -> {
                var a = engine.deps.aquarium().status();
                j.send(p, "tank", a.stage(), a.species(), a.donatable());
                j.send(p, "donate");
                j.send(p, "showcase");
                j.send(p, "memory");
                j.send(p, "seasons");
                engine.api
                        .service(ServerProgressService.class)
                        .ifPresent(
                                s -> {
                                    var _ =
                                            s.climaxStatus()
                                                    .thenAcceptAsync(
                                                            status -> {
                                                                if (!j.ready(p)) return;
                                                                j.send(
                                                                        p,
                                                                        "global",
                                                                        rate(status.donationRate()),
                                                                        rate(status.requiredRate()),
                                                                        status.clears(),
                                                                        status.requiredClears(),
                                                                        status.activePlayers());
                                                            },
                                                            engine.tasks.main());
                                });
            }
            case "빙해" -> {
                j.send(p, "ice");
                j.send(p, "ice_craft");
                j.send(p, "deep");
                j.send(p, "last");
                j.send(p, "future");
            }
            default -> {}
        }
        j.send(p, "menu");
    }

    private void board(Player p) {
        var _ =
                engine.drawBoard(p, "daily")
                        .thenAcceptAsync(
                                result -> {
                                    if (!j.ready(p) || result.isEmpty()) return;
                                    var b = result.get();
                                    if (b.remainingPicks() <= 0) {
                                        j.send(p, "chosen");
                                        return;
                                    }
                                    String region = "region/" + region(p);
                                    b.offers().stream()
                                            .map(engine::def)
                                            .flatMap(Optional::stream)
                                            .filter(
                                                    d ->
                                                            j.book.state(p, d)
                                                                    == wiki.creeper.harbor.quest.api
                                                                            .QuestState.AVAILABLE)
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
                                            .ifPresent(
                                                    d ->
                                                            j.send(
                                                                    p,
                                                                    "daily",
                                                                    d.name(),
                                                                    b.remainingPicks()));
                                },
                                engine.tasks.main());
    }

    private static String rate(double value) {
        return String.format(Locale.ROOT, "%.1f", 100 * value);
    }
}
