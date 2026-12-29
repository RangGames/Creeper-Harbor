package wiki.creeper.harbor.quest.service;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.core.api.event.CurrencyChangedEvent;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.fishing.api.event.TrapHarvestEvent;
import wiki.creeper.harbor.jobs.api.event.JobAdvancedEvent;
import wiki.creeper.harbor.jobs.api.event.SkillAllocatedEvent;
import wiki.creeper.harbor.quest.api.event.QuestAcceptedEvent;
import wiki.creeper.harbor.quest.api.event.QuestCompletedEvent;

/**
 * Play-only companion to main quests. Never changes acceptance, tracking or inventory on its own.
 */
public final class Journey implements Listener {
    final QuestEngine engine;
    final JourneyBook book;
    final JourneyDetails details;
    private final Map<UUID, Long> opened = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();
    private final Map<UUID, Hint> pending = new HashMap<>();

    private record Hint(int weight, String topic, String page) {}

    static final String PERMISSION = "harbor.quest";
    private static final String SILENT = "settings/journey_quiet";
    private static final List<String> TOPICS =
            List.of(
                    "1장", "2장", "3장", "4장", "남은", "주민", "실습", "전직", "제작", "도감", "선박", "통발", "난파선",
                    "불꽃", "항구", "생활", "교류", "기록", "빙해", "알림", "안내");

    public Journey(QuestEngine engine) {
        this.engine = engine;
        book = new JourneyBook(this);
        details = new JourneyDetails(this);
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("여정")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission(PERMISSION)
                                                && engine.api.messages().has("journey.title"))
                        .executes(c -> show((Player) c.getSource().getSender(), ""))
                        .then(
                                Commands.argument("page", StringArgumentType.greedyString())
                                        .suggests(
                                                (ctx, b) -> {
                                                    for (String name : TOPICS)
                                                        if (name.startsWith(b.getRemaining()))
                                                            b.suggest(name);
                                                    return b.buildFuture();
                                                })
                                        .executes(
                                                c ->
                                                        show(
                                                                (Player) c.getSource().getSender(),
                                                                StringArgumentType.getString(
                                                                        c, "page"))))
                        .build(),
                "항구 여정",
                List.of());
    }

    private int show(Player p, String raw) {
        if (!canOpen(p)) return 0;
        long now = System.currentTimeMillis();
        if (now - opened.getOrDefault(p.getUniqueId(), 0L) < 350) return 0;
        opened.put(p.getUniqueId(), now);
        open(p, new JourneyPage.Route(raw.strip()));
        return 1;
    }

    boolean canOpen(Player p) {
        return ready(p)
                && p.hasPermission(PERMISSION)
                && !engine.api.players().frozen(p.getUniqueId());
    }

    boolean quiet(Player p) {
        return has(p, SILENT);
    }

    /** A dialog response is already once-only. Do not throttle a fast next/back click. */
    void open(Player p, JourneyPage.Route route) {
        if (!canOpen(p)) return;
        String[] args = route.path().split("\\s+", 3);
        String arg = args.length > 1 ? args[1] : "";
        var page = new JourneyPage(this, p, route);
        switch (args[0]) {
            case "알림" -> {
                boolean silent = quiet(p);
                var save =
                        silent
                                ? engine.api.flags().unsetPlayer(p.getUniqueId(), SILENT)
                                : engine.api
                                        .flags()
                                        .setPlayer(p.getUniqueId(), FlagService.Scope.PERM, SILENT);
                if (route.trail().isEmpty()) {
                    var _ =
                            save.whenCompleteAsync(
                                    (value, error) -> {
                                        if (!canOpen(p)) return;
                                        if (error == null) send(p, silent ? "on" : "off");
                                        else p.sendMessage(page.ui("unavailable"));
                                    },
                                    engine.tasks.main());
                } else {
                    page.load(save, ignored -> page.text(silent ? "on" : "off"));
                }
            }
            case "길" -> book.guide(page, arg);
            case "1장", "2장", "3장", "4장", "남은", "주민", "실습" -> book.list(page, args[0], arg);
            case "안내" -> book.more(page);
            case "추천" -> book.suggestions(page, arg);
            case "전직" -> details.career(page);
            case "제작" -> {
                page.text("carbon");
                page.text("heatproof");
                page.text("workbench");
                if (has(p, "visited/coral_isles")) record(engine, p, "carbon");
                page.show();
            }
            case "도감" -> details.collection(page, arg, args.length > 2 ? args[2] : "");
            case "선박" -> details.ships(page);
            case "통발" -> details.traps(page);
            case "난파선", "불꽃" -> details.boss(page, args[0].equals("불꽃"));
            case "생활", "교류", "기록", "항구", "빙해" -> details.topic(page, args[0]);
            default -> book.home(new JourneyPage(this, p, new JourneyPage.Route("")));
        }
    }

    boolean ready(Player p) {
        return p.isOnline()
                && engine.api.players().get(p.getUniqueId()).isPresent()
                && engine.api.messages().has("journey.title")
                && !engine.isViewOnly();
    }

    boolean has(Player p, String key) {
        return engine.api.flags().hasPlayer(p.getUniqueId(), key);
    }

    boolean done(Player p, String path) {
        return engine.isCompleted(p.getUniqueId(), QuestId.parse("quest/" + path));
    }

    public static void record(QuestEngine e, Player p, String key) {
        var flags = e.api.flags();
        String flag = "journey/" + key;
        if (!flags.hasPlayer(p.getUniqueId(), flag)) {
            var _ = flags.setPlayer(p.getUniqueId(), FlagService.Scope.SEASON, flag);
        }
    }

    static TagResolver[] values(Object... values) {
        var args = new TagResolver[values.length];
        for (int i = 0; i < values.length; i++)
            args[i] = Placeholder.unparsed("v" + i, String.valueOf(values[i]));
        return args;
    }

    Component line(String key, Object... values) {
        return engine.api.messages().get("journey." + key, values(values));
    }

    void send(Player p, String key, Object... values) {
        p.sendMessage(RegionCoordinates.filter(engine.api, p, line(key, values)));
    }

    void link(Player p, String key, String page, Object... values) {
        p.sendMessage(line(key, values).clickEvent(ClickEvent.runCommand("/여정 " + page)));
    }

    /** Merge bursts from a single transaction; first visits outrank generic reminders. */
    private void hint(UUID id, int weight, String topic, String page) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || !ready(p) || has(p, SILENT)) return;
        var next = new Hint(weight, topic, page);
        if (pending.containsKey(id)) {
            pending.merge(id, next, (a, b) -> a.weight() > b.weight() ? a : b);
            return;
        }
        pending.put(id, next);
        var _ =
                engine.tasks.later(
                        45,
                        () -> {
                            if (!p.isOnline()) return;
                            var h = pending.remove(id);
                            if (h == null || !ready(p) || has(p, SILENT)) return;
                            long now = System.currentTimeMillis();
                            if (h.weight() < 7
                                    && now - last.getOrDefault(id, 0L)
                                            < (h.weight() >= 5 ? 3500 : 40000)) return;
                            if (!done(p, "main/ch1_first_cast") && h.weight() < 6) return;
                            last.put(id, now);
                            if (h.topic().equals("near")) book.near(p, h.page());
                            else link(p, "hint." + h.topic(), h.page());
                        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        var _ =
                engine.tasks.later(
                        100,
                        () -> {
                            if (!ready(p)) return;
                            history(p);
                            recoverDig(p);
                            if (!done(p, "main/ch1_first_cast")) return;
                            if (!has(p, SILENT)
                                    && (has(p, "journey/placed") || done(p, "main/ch2_the_thing")))
                                details.notifyTraps(p, true);
                            if (!has(p, "journey/welcome") && !has(p, SILENT)) {
                                link(p, "hint.start", "");
                                record(engine, p, "welcome");
                                last.put(p.getUniqueId(), System.currentTimeMillis());
                            }
                        });
    }

    /** Recover missing flags and the one-shot vault lesson without firing a second loot event. */
    private void recoverDig(Player p) {
        var id = p.getUniqueId();
        var vault = QuestId.parse("quest/region/lesson_5_08_vault");
        var entry = engine.api.players().get(p).get(QuestEngine.COMPONENT).entries().get(vault);
        boolean waiting = VaultRecovery.waiting(entry, engine.season());
        if (!waiting && has(p, "journey/dig")) return;
        int season = engine.season();
        engine.api
                .service(wiki.creeper.harbor.world.api.TreasureHistory.class)
                .ifPresent(
                        history -> {
                            var _ =
                                    history.latestDig(id)
                                            .thenAcceptAsync(
                                                    latest -> {
                                                        if (latest <= 0
                                                                || !ready(p)
                                                                || engine.season() != season
                                                                || engine.api.players().frozen(id))
                                                            return;
                                                        record(engine, p, "dig");
                                                        if (!waiting) return;
                                                        var live =
                                                                engine.api
                                                                        .players()
                                                                        .get(p)
                                                                        .get(QuestEngine.COMPONENT)
                                                                        .entries()
                                                                        .get(vault);
                                                        if (VaultRecovery.qualifies(
                                                                live, season, latest)) {
                                                            engine.progressWith(
                                                                    p,
                                                                    "practice",
                                                                    (def, o) ->
                                                                            def.id().equals(vault)
                                                                                    && o.target()
                                                                                            .raw()
                                                                                            .equals(
                                                                                                    "treasure"),
                                                                    1,
                                                                    true);
                                                        }
                                                    },
                                                    engine.tasks.main())
                                            .exceptionally(
                                                    error -> {
                                                        engine.log.warn(
                                                                "이번 시즌 발굴 이력 확인 실패: {}", id, error);
                                                        return null;
                                                    });
                        });
    }

    void history(Player p) {
        UUID id = p.getUniqueId();
        if (!has(p, "journey/skills")
                && engine.deps.jobs().skills(id).values().stream().anyMatch(n -> n > 0))
            record(engine, p, "skills");
        if (!has(p, "journey/trade"))
            for (String stop :
                    List.of(
                            "west_cove",
                            "river_bend",
                            "palm_island",
                            "lonely_isle",
                            "seal_rock",
                            "smoke_isle")) {
                if (has(p, "voyage/paid/" + stop)) {
                    record(engine, p, "trade");
                    break;
                }
            }
        if (has(p, "boss_clear/wreck_moray")) record(engine, p, "wreck");
        if (has(p, "boss_clear/flame_king_carp")) record(engine, p, "flame");
        details.chartHistory(p);
        if (engine.deps.titles().equipped(id).isPresent()) record(engine, p, "title");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void given(wiki.creeper.harbor.npc.api.event.GiftGivenEvent e) {
        var p = e.player();
        if (!has(p, "journey/neighbors")) {
            record(engine, p, "neighbors");
            hint(p.getUniqueId(), 3, "gift", "교류");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void equipped(wiki.creeper.harbor.season.api.event.TitleEquippedEvent e) {
        var p = Bukkit.getPlayer(e.player());
        if (p != null && e.title() != null) record(engine, p, "title");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void title(wiki.creeper.harbor.season.api.event.TitleGrantedEvent e) {
        var p = Bukkit.getPlayer(e.player());
        if (p != null && !has(p, "journey/title")) hint(e.player(), 2, "title", "기록");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void recordBroken(wiki.creeper.harbor.collection.api.event.RecordBrokenEvent e) {
        var p = Bukkit.getPlayer(e.player());
        if (p != null && !has(p, "journey/gallery")) hint(e.player(), 2, "record", "기록");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void warning(wiki.creeper.harbor.world.api.event.SeaEventWarnEvent e) {
        weather(e.seaEvent().type().key());
    }

    private void weather(String event) {
        for (var p : Bukkit.getOnlinePlayers()) {
            if (ready(p) && done(p, "main/ch1_harbor_rebuild"))
                hint(p.getUniqueId(), 2, "sea_" + event, "생활");
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        last.remove(e.getPlayer().getUniqueId());
        opened.remove(e.getPlayer().getUniqueId());
        pending.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void skills(SkillAllocatedEvent e) {
        Player p = Bukkit.getPlayer(e.player());
        if (p != null && e.rank() > 0) record(engine, p, "skills");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void cash(CurrencyChangedEvent e) {
        if (e.delta() <= 0 || e.currency() != Currency.MULBINEUL) return;
        Player p = Bukkit.getPlayer(e.player());
        if (p != null
                && !has(p, "journey/skills")
                && !has(p, "journey/scale_tip")
                && done(p, "main/ch1_first_cast")) {
            hint(e.player(), 5, "skill", "길 journey_skills");
            record(engine, p, "scale_tip");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void advanced(JobAdvancedEvent e) {
        if (e.tier().level() == 2) hint(e.player(), 6, "specialty", "길 journey_specialty");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void catchFish(FishCaughtEvent e) {
        Player p = e.getPlayer();
        if (e.source() == CatchSource.ROD && has(p, "jobs/technique/common"))
            record(engine, p, "breath");
        if (e.firstCatch() && !has(p, "journey/first_entry") && done(p, "main/ch1_first_cast")) {
            record(engine, p, "first_entry");
            hint(p.getUniqueId(), 1, "record", "기록");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void harvest(TrapHarvestEvent e) {
        if (!e.fish().isEmpty()) record(engine, e.getPlayer(), "harvest");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void changed(PlayerFlagChangedEvent e) {
        if (e.value() == null) return;
        Player p = Bukkit.getPlayer(e.player());
        if (p == null) return;
        String f = e.flag();
        if (f.startsWith("voyage/paid/")) record(engine, p, "trade");
        switch (f) {
            case "visited/swamp", "visited/coral_isles", "visited/lava_lake" ->
                    hint(e.player(), 7, "near", f.substring(8));
            case "journey/map" -> hint(e.player(), 5, "map", "길 journey_treasure");
            case "journey/placed" -> hint(e.player(), 4, "bait", "통발");
            case "boss_clear/wreck_moray" -> record(engine, p, "wreck");
            case "boss_clear/flame_king_carp" -> record(engine, p, "flame");
            default -> {}
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void accepted(QuestAcceptedEvent e) {
        Player p = e.player();
        UUID id = p.getUniqueId();
        String key = e.quest().id().name();
        if (key.equals("second_advance")) hint(id, 6, "fee", "전직");
        if (key.startsWith("journey_")) history(p);
        if (key.equals("journey_trap") || key.equals("lesson_2_09_reeds"))
            details.notifyTraps(p, false);
        if (key.equals("ch4_powder_depot")) hint(id, 5, "powder", "도감 용암");
        if (key.equals("ch4_into_the_nether")) hint(id, 4, "lava", "도감 용암");
        if (key.equals("ch3_coral_invite")) hint(id, 3, "coral", "도감 산호");
        if (key.equals("lesson_1_04_coal")) hint(id, 3, "forge", "길 journey_forge");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void completed(QuestCompletedEvent e) {
        UUID id = e.player();
        String name = e.quest().id().name();
        switch (name) {
            case "ch1_first_cast" -> hint(id, 6, "first", "길 journey_skills");
            case "ch1_harbor_rebuild" -> hint(id, 5, "board", "항구");
            case "ch1_frayed_rope" -> hint(id, 4, "tools", "생활");
            case "ch1_claw_marks" -> hint(id, 5, "ship", "길 lesson_1_07_wood");
            case "ch1_wick_test" -> hint(id, 4, "crew", "교류");
            case "ch1_dark_lighthouse" -> hint(id, 5, "harbor", "1장");
            case "ch2_swamp_path" -> hint(id, 6, "swamp", "2장");
            case "ch2_drowned_notes" -> hint(id, 5, "fly", "길 journey_flight");
            case "ch2_the_thing" -> hint(id, 5, "trap", "길 journey_trap");
            case "ch2_silent_supper" -> hint(id, 3, "cook", "길 lesson_1_05_fire");
            case "ch2_shell_mark" -> hint(id, 3, "islet", "길 journey_islet");
            case "ch2_hermit_riddle" -> hint(id, 5, "trade", "길 journey_trade");
            case "ch3_coral_invite", "ch3_pinholes" -> hint(id, 6, "fee", "전직");
            case "ch3_reverse_chart" -> hint(id, 6, "wreck", "난파선");
            case "ch3_first_fish_rite" -> hint(id, 5, "tank", "기록");
            case "ch3_kept_promise" -> hint(id, 6, "fee", "전직");
            case "ch4_fire_ship_rumor" -> hint(id, 6, "lava", "도감 용암");
            case "ch4_into_the_nether" -> hint(id, 6, "cinder", "4장");
            case "ch4_missing_cargo" -> hint(id, 5, "powder", "도감 용암");
            case "ch4_powder_depot" -> hint(id, 5, "plot", "길 journey_plot");
            case "ch4_carbon_copy" -> hint(id, 4, "record", "기록");
            case "ch4_logbook_2" -> hint(id, 7, "end", "남은");
            case "lesson_1_04_coal" -> hint(id, 4, "forge", "길 journey_forge");
            case "lesson_1_07_wood", "journey_yard" -> hint(id, 4, "chart", "길 journey_chart");
            case "lesson_1_09_letter", "post_intro" -> hint(id, 3, "letter", "교류");
            case "lesson_2_10_crew" -> hint(id, 3, "crew", "길 journey_crew");
            case "lesson_3_05_auction" -> hint(id, 4, "orders", "길 journey_orders");
            case "lesson_1_06_glass" -> hint(id, 4, "title", "길 journey_title");
            case "lesson_3_09_frame" -> hint(id, 4, "record", "길 journey_gallery");
            case "lesson_2_12_ribbon" -> hint(id, 4, "letter", "길 journey_neighbors");
            case "lesson_3_02_board" -> hint(id, 3, "craft", "제작");
            case "journey_trap" -> hint(id, 4, "harvest", "길 lesson_2_09_reeds");
            case "journey_trade" -> hint(id, 4, "yard", "선박");
            default -> {
                if (name.startsWith("tale_") || name.endsWith("_intro")) hint(id, 1, "next", "주민");
            }
        }
    }
}
