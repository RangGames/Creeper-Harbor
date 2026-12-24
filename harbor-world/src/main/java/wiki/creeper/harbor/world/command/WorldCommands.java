package wiki.creeper.harbor.world.command;

import static wiki.creeper.harbor.world.command.CommandSupport.player;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.gui.HarborPanel;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.IsletService;
import wiki.creeper.harbor.world.chart.ChartManager;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.housing.DecorManager;
import wiki.creeper.harbor.world.housing.HousingManager;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;
import wiki.creeper.harbor.world.ride.RideManager;
import wiki.creeper.harbor.world.sea.EventCalendarMenu;
import wiki.creeper.harbor.world.sea.SeaEventManager;
import wiki.creeper.harbor.world.sea.SeaEventScheduler;
import wiki.creeper.harbor.world.ship.ShipManager;
import wiki.creeper.harbor.world.spot.SpotManager;

/**
 * /해도 · /부두 · /선박 · /조선소 · /비행선 · /노틸러스 (chart, dock, ship, shipyard, airship, nautilus), /harbor
 * world … (docs 20 8.5).
 */
public final class WorldCommands {

    private final WorldKit kit;
    private final RegionManager regions;
    private final ChartManager charts;
    private final VoyageGuide guide;

    public VoyageGuide guide() {
        return guide;
    }

    private final ShipManager ships;
    private final HousingManager housing;
    private final DecorManager decor;
    private final RideManager rides;
    private final SailingMap sailing;
    private final wiki.creeper.harbor.world.sea.SeaReport report;
    private final CommandSupport support;
    private final WorldAdminCommands admin;

    public WorldCommands(
            WorldKit kit,
            RegionManager regions,
            ChartManager charts,
            ShipManager ships,
            HousingManager housing,
            DecorManager decor,
            RideManager rides,
            SeaEventManager events,
            SeaEventScheduler scheduler,
            SpotManager spots) {
        this.kit = kit;
        this.regions = regions;
        this.charts = charts;
        this.ships = ships;
        this.guide = new VoyageGuide(kit, regions, charts, ships, events);
        this.housing = housing;
        this.decor = decor;
        this.rides = rides;
        report = new wiki.creeper.harbor.world.sea.SeaReport(kit, regions, events, spots, guide);
        sailing = new SailingMap(kit, regions, guide, rides, spots);
        this.support = new CommandSupport(kit);
        this.admin =
                new WorldAdminCommands(
                        kit, regions, charts, ships, housing, events, scheduler, spots, support);
    }

    // ------------------------------------------------------------------ player commands

    public void registerPlayerCommands(Commands commands) {
        report.register(commands);
        var help = new FieldHelp(kit, regions, housing);
        commands.register(
                Commands.literal("철제련")
                        .requires(src -> src.getSender().hasPermission("harbor.world.travel"))
                        .executes(ctx -> player(ctx, sailing::smelt))
                        .build(),
                "철 조각 9개를 철괴로",
                List.of());
        commands.register(
                Commands.literal("벌목")
                        .requires(src -> src.getSender().hasPermission("harbor.world.travel"))
                        .executes(ctx -> player(ctx, sailing::timber))
                        .build(),
                "선착장에서 선박 목재 수집",
                List.of("유목"));
        commands.register(
                Commands.literal("항해지도")
                        .requires(src -> src.getSender().hasPermission("harbor.world.travel"))
                        .executes(ctx -> player(ctx, sailing::open))
                        .build(),
                "발견한 정류장과 어장",
                List.of("지도"));
        commands.register(
                Commands.literal("탈출").executes(ctx -> player(ctx, help::escape)).build(),
                "현재 해역 안전 지점으로 이동",
                List.of());
        commands.register(
                Commands.literal("가방").executes(ctx -> player(ctx, help::bag)).build(),
                "개인 엔더 상자 열기",
                List.of());
        EventCalendarMenu calendar = new EventCalendarMenu(kit);
        commands.register(
                Commands.literal("달력").executes(ctx -> player(ctx, calendar::open)).build(),
                "항구 이벤트 달력",
                List.of("이벤트", "일정"));
        commands.register(
                Commands.literal("항해")
                        .requires(src -> src.getSender().hasPermission("harbor.world.chart"))
                        .executes(ctx -> player(ctx, p -> chartDialog(p, null)))
                        .then(
                                Commands.literal("무역")
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p -> ships.trade().open(p, guide))))
                        .then(
                                Commands.literal("무인도")
                                        .requires(
                                                source ->
                                                        kit.api()
                                                                .service(IsletService.class)
                                                                .isPresent())
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p ->
                                                                        kit.api()
                                                                                .service(
                                                                                        IsletService
                                                                                                .class)
                                                                                .ifPresent(
                                                                                        islands ->
                                                                                                islands
                                                                                                        .open(
                                                                                                                p)))))
                        .then(Commands.literal("탐사").executes(ctx -> player(ctx, guide::survey)))
                        .then(
                                Commands.literal("용암")
                                        .executes(ctx -> player(ctx, p -> passage(p, "lava_lake"))))
                        .then(
                                Commands.literal("공허")
                                        .executes(ctx -> player(ctx, p -> passage(p, "void_sea"))))
                        .then(
                                Commands.literal("귀항")
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p -> {
                                                                    var world =
                                                                            kit.worldId(
                                                                                    WorldKit.loc(
                                                                                            p));
                                                                    if (world.equals(
                                                                                    "harbor_nether")
                                                                            || world.equals(
                                                                                    "harbor_end"))
                                                                        passage(p, "harbor");
                                                                    else guide.home(p);
                                                                })))
                        .then(Commands.literal("건너뛰기").executes(ctx -> player(ctx, guide::skip)))
                        .then(Commands.literal("취소").executes(ctx -> player(ctx, guide::cancel)))
                        .then(
                                regionArg()
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p ->
                                                                        guide.start(
                                                                                p,
                                                                                region(ctx)
                                                                                        .orElse(
                                                                                                null)))))
                        .build());
        commands.register(
                Commands.literal("해도")
                        .requires(src -> src.getSender().hasPermission("harbor.world.chart"))
                        .executes(ctx -> player(ctx, p -> chartDialog(p, null)))
                        .then(
                                regionArg()
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p ->
                                                                        chartDialog(
                                                                                p,
                                                                                region(ctx)
                                                                                        .orElse(
                                                                                                null)))))
                        .then(
                                Commands.literal("지도")
                                        .then(
                                                regionArg()
                                                        .executes(
                                                                ctx ->
                                                                        player(
                                                                                ctx,
                                                                                p ->
                                                                                        chartMap(
                                                                                                p,
                                                                                                ctx)))))
                        .build(),
                "지역 해도 완성도",
                List.of());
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
                        .then(
                                Commands.literal("순위")
                                        .executes(ctx -> player(ctx, p -> housing.browse(p, "성장"))))
                        .then(
                                Commands.literal("협업")
                                        .executes(ctx -> player(ctx, p -> housing.browse(p, "협업"))))
                        .then(
                                Commands.literal("최근")
                                        .executes(ctx -> player(ctx, p -> housing.browse(p, "최근"))))
                        .then(
                                Commands.literal("추천목록")
                                        .executes(ctx -> player(ctx, p -> housing.browse(p, "추천"))))
                        .then(
                                Commands.literal("메뉴")
                                        .executes(ctx -> player(ctx, housing::openMenu)))
                        .then(Commands.literal("정보").executes(ctx -> player(ctx, housing::info)))
                        .then(HousingArgs.browse(housing))
                        .then(Commands.literal("경계").executes(ctx -> player(ctx, housing::border)))
                        .then(Commands.literal("확장").executes(ctx -> player(ctx, housing::expand)))
                        .then(
                                Commands.literal("랜덤")
                                        .executes(ctx -> player(ctx, housing::randomVisit)))
                        .then(
                                Commands.literal("방명록")
                                        .executes(ctx -> player(ctx, housing::guestbook))
                                        .then(HousingArgs.text("쓰기", housing::writeGuestbook)))
                        .then(HousingArgs.text("이름", housing::setName))
                        .then(HousingArgs.text("인사말", housing::setGreeting))
                        .then(
                                HousingArgs.choice(
                                        "시간",
                                        List.of("새벽", "낮", "노을", "밤", "기본"),
                                        housing::setTime))
                        .then(
                                HousingArgs.choice(
                                        "날씨", List.of("맑음", "비", "기본"), housing::setWeather))
                        .then(HousingArgs.name("추방", (p, n) -> housing.kick(p, n)))
                        .then(HousingArgs.name("차단", (p, n) -> housing.ban(p, n, true)))
                        .then(HousingArgs.name("차단해제", (p, n) -> housing.ban(p, n, false)))
                        .then(
                                Commands.literal("방문")
                                        .executes(ctx -> player(ctx, p -> housing.browse(p, "인기")))
                                        .then(
                                                Commands.argument("name", StringArgumentType.word())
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
                        .then(
                                Commands.literal("방문자")
                                        .then(
                                                Commands.literal("추가")
                                                        .then(
                                                                Commands.argument(
                                                                                "name",
                                                                                StringArgumentType
                                                                                        .word())
                                                                        .executes(
                                                                                ctx ->
                                                                                        player(
                                                                                                ctx,
                                                                                                p ->
                                                                                                        housing
                                                                                                                .member(
                                                                                                                        p,
                                                                                                                        StringArgumentType
                                                                                                                                .getString(
                                                                                                                                        ctx,
                                                                                                                                        "name"),
                                                                                                                        true)))))
                                        .then(
                                                Commands.literal("제거")
                                                        .then(
                                                                Commands.argument(
                                                                                "name",
                                                                                StringArgumentType
                                                                                        .word())
                                                                        .executes(
                                                                                ctx ->
                                                                                        player(
                                                                                                ctx,
                                                                                                p ->
                                                                                                        housing
                                                                                                                .member(
                                                                                                                        p,
                                                                                                                        StringArgumentType
                                                                                                                                .getString(
                                                                                                                                        ctx,
                                                                                                                                        "name"),
                                                                                                                        false))))))
                        .build(),
                "나의 항구",
                List.of("섬", "나의항구", "항구"));
        commands.register(
                Commands.literal("선박")
                        .requires(src -> src.getSender().hasPermission("harbor.world.ship"))
                        .executes(ctx -> player(ctx, p -> ships.summon(p, -1)))
                        .then(
                                Commands.literal("소환")
                                        .executes(ctx -> player(ctx, p -> ships.summon(p, -1))))
                        .then(
                                Commands.literal("회수")
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p ->
                                                                        kit.send(
                                                                                p,
                                                                                ships.recallOwned(
                                                                                                p
                                                                                                        .getUniqueId())
                                                                                        ? "world.ship.recalled"
                                                                                        : "world.ship.none_afloat"))))
                        .then(Commands.literal("화물").executes(ctx -> player(ctx, ships::openCargo)))
                        .then(Commands.literal("정보").executes(ctx -> player(ctx, this::shipInfo)))
                        .build(),
                "선박 소환·회수",
                List.of());
        commands.register(
                Commands.literal("조선소")
                        .requires(src -> src.getSender().hasPermission("harbor.world.ship"))
                        .executes(ctx -> player(ctx, this::yard))
                        .build(),
                "조선소 (선박 구매·업그레이드·수리)",
                List.of());
        commands.register(
                Commands.literal("비행선")
                        .requires(src -> src.getSender().hasPermission("harbor.world.travel"))
                        .executes(ctx -> player(ctx, p -> rides.boardOrChoose(p, null)))
                        .then(
                                Commands.literal("취소")
                                        .executes(ctx -> player(ctx, rides::cancelQueue)))
                        .then(
                                regionArg()
                                        .executes(
                                                ctx ->
                                                        player(
                                                                ctx,
                                                                p ->
                                                                        rides.boardOrChoose(
                                                                                p,
                                                                                region(ctx)
                                                                                        .orElse(
                                                                                                null)))))
                        .build(),
                "항구 비행선 노선",
                List.of());
        commands.register(
                Commands.literal("노틸러스")
                        .requires(src -> src.getSender().hasPermission("harbor.world.travel"))
                        .executes(ctx -> player(ctx, rides::rent))
                        .build(),
                "심해 탈것 대여",
                List.of());
    }

    /** Shipyard: within 8 blocks of a shipyard facility (anywhere with the bypass permission). */
    public void yard(Player player) {
        if (!player.hasPermission(RegionManager.BYPASS)
                && !nearStation(player, RegionExt.StationType.SHIPYARD)) {
            kit.send(player, "world.yard.far");
            return;
        }
        ships.openYard(player);
    }

    /** Cross-dimensional trips depart from the harbor and preserve equipment and tier checks. */
    private void passage(Player p, String destination) {
        var source = regions.entryAt(WorldKit.loc(p));
        boolean home = destination.equals("harbor");
        if (source.isEmpty()
                || p.isInsideVehicle()
                || WorldKit.loc(p).subtract(0, 0.15, 0).getBlock().isPassable()
                || (!home && !source.get().id().equals(RegionId.parse("harbor:region/harbor")))
                || (home
                        && !List.of("harbor_nether", "harbor_end")
                                .contains(source.get().def().world()))) {
            kit.send(p, "world.sail.passage_origin");
            return;
        }
        var target = kit.index().get(RegionId.parse("harbor:region/" + destination));
        if (target.isEmpty() || kit.bukkitWorld(target.get().def().world()) == null) {
            kit.send(p, "world.route.unavailable");
            return;
        }
        var region = target.get();
        var status = regions.unlockStatus(p, region.id());
        if (!status.allowed()) {
            regions.showRequirements(p, region, status);
            return;
        }
        regions.travel(p, region.id(), "passage");
    }

    private boolean nearStation(Player player, RegionExt.StationType type) {
        Location at = WorldKit.loc(player);
        String world = kit.worldId(at);
        for (WorldIndex.Entry e : kit.index().regions()) {
            if (!e.def().world().equals(world)) {
                continue;
            }
            for (RegionExt.Station s : e.ext().stations()) {
                if (s.type() == type
                        && at.distanceSquared(
                                        new Location(
                                                at.getWorld(), s.at().x(), s.at().y(), s.at().z()))
                                <= 64) {
                    return true;
                }
            }
        }
        return false;
    }

    public void chartDialog(Player player, @Nullable RegionId only) {
        openChart(player, only, 0);
    }

    private void openChart(Player player, @Nullable RegionId only, int page) {
        var progress = charts.progress(player.getUniqueId());
        var route =
                kit.index().regions().stream().filter(e -> progress.containsKey(e.id())).toList();
        int start = page * 7;
        int pages = Math.max(1, (route.size() + 6) / 7);
        if (only != null) {
            for (int i = 0; i < route.size(); i++) {
                if (route.get(i).id().equals(only)) {
                    page = i / 7;
                    start = page * 7;
                    break;
                }
            }
        }
        Component caption =
                kit.api()
                        .messages()
                        .get("world.chart.title")
                        .append(
                                Component.text(
                                        "  ·  탐험 기록  " + (page + 1) + "/" + pages,
                                        NamedTextColor.GOLD));
        Menu menu = new Menu(HarborPanel.CHART.title(caption), 5);
        for (int i = 0; i < 7 && start + i < route.size(); i++) {
            var region = route.get(start + i);
            var id = region.id();
            var stats = progress.get(id);
            if (stats == null) continue;
            boolean visited = regions.hasVisited(player.getUniqueId(), id);
            var name =
                    kit.api()
                            .messages()
                            .get(
                                    visited ? "world.chart.line" : "world.chart.line_unvisited",
                                    Placeholder.parsed("name", region.def().name()),
                                    Placeholder.unparsed(
                                            "percent",
                                            String.format(
                                                    Locale.ROOT, "%.1f", stats.ratio() * 100)),
                                    Placeholder.unparsed(
                                            "steps", String.valueOf(stats.claimedSteps())));
            int slot = 10 + i + (i % 2) * 18;
            Material icon =
                    id.equals(only) ? Material.COMPASS : visited ? Material.MAP : Material.GRAY_DYE;
            menu.button(
                    slot,
                    MenuIcons.of(icon, name, guide.lore(player, region, visited)),
                    event -> {
                        boolean sail = event.isRightClick();
                        if (!sail && (!visited || !event.isLeftClick())) return;
                        afterClick(
                                player,
                                menu,
                                () -> {
                                    player.closeInventory();
                                    if (sail) guide.start(player, id);
                                    else player.performCommand("해도 지도 " + id.id().name());
                                });
                    });
        }
        sailingButton(
                menu, player, 41, Material.CHEST, "trade", () -> ships.trade().open(player, guide));
        sailingButton(menu, player, 38, Material.SPYGLASS, "explore", () -> guide.survey(player));
        kit.api()
                .service(IsletService.class)
                .ifPresent(
                        islands ->
                                sailingButton(
                                        menu,
                                        player,
                                        39,
                                        Material.COMPASS,
                                        "islet",
                                        () -> islands.open(player)));
        sailingButton(menu, player, 40, Material.COMPASS, "home", () -> guide.home(player));
        sailingButton(menu, player, 42, Material.BARRIER, "stop", () -> guide.cancel(player));
        int current = page;
        if (page > 0)
            menu.button(
                    37,
                    MenuIcons.of(Material.ARROW, Component.text("이전 해역"), List.of()),
                    event -> afterClick(player, menu, () -> openChart(player, null, current - 1)));
        if (page + 1 < pages)
            menu.button(
                    43,
                    MenuIcons.of(Material.ARROW, Component.text("다음 해역"), List.of()),
                    event -> afterClick(player, menu, () -> openChart(player, null, current + 1)));
        menu.open(player);
    }

    private void sailingButton(
            Menu menu, Player player, int slot, Material icon, String key, Runnable run) {
        var msg = kit.api().messages();
        menu.button(
                slot,
                MenuIcons.of(
                        icon,
                        msg.get("world.sail." + key),
                        List.of(msg.get("world.sail." + key + "_hint"))),
                event ->
                        afterClick(
                                player,
                                menu,
                                () -> {
                                    player.closeInventory();
                                    run.run();
                                }));
    }

    private void afterClick(Player player, Menu menu, Runnable action) {
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    if (player.isOnline()
                                            && menu.equals(
                                                    player.getOpenInventory()
                                                            .getTopInventory()
                                                            .getHolder(false))) action.run();
                                });
    }

    private void chartMap(Player player, CommandContext<CommandSourceStack> ctx) {
        Optional<RegionId> region = region(ctx);
        if (region.isEmpty() || !regions.hasVisited(player.getUniqueId(), region.get())) {
            kit.send(player, "world.chart.not_visited");
            return;
        }
        charts.chartItem(player, region.get())
                .ifPresentOrElse(
                        item -> kit.give(player, item),
                        () -> kit.send(player, "world.chart.no_map"));
    }

    private void shipInfo(Player player) {
        var list = ships.ships(player.getUniqueId());
        if (list.isEmpty()) {
            kit.send(player, "world.ship.none");
            return;
        }
        for (var s : list) {
            kit.send(
                    player,
                    "world.ship.info",
                    Placeholder.unparsed("name", s.name()),
                    Placeholder.unparsed("state", s.state().name()),
                    Placeholder.unparsed("durability", String.valueOf(s.durability())),
                    Placeholder.unparsed("max", String.valueOf(s.maxDurability())),
                    Placeholder.unparsed(
                            "speed",
                            String.valueOf(
                                    s.level(wiki.creeper.harbor.world.api.UpgradePath.SPEED))),
                    Placeholder.unparsed(
                            "cargo",
                            String.valueOf(
                                    s.level(wiki.creeper.harbor.world.api.UpgradePath.CARGO))),
                    Placeholder.unparsed(
                            "hull",
                            String.valueOf(
                                    s.level(wiki.creeper.harbor.world.api.UpgradePath.HULL))));
        }
    }

    // ------------------------------------------------------------------ admin commands

    /**
     * /harbor world … (Core applies the harbor.admin.world permission; subcommands use
     * harbor.admin.world.&lt;command&gt;).
     */
    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        return admin.build()
                .then(
                        Commands.literal("docktrial")
                                .requires(
                                        s ->
                                                s.getSender()
                                                        instanceof
                                                        org.bukkit.command.ConsoleCommandSender)
                                .executes(
                                        ctx -> {
                                            decor.trial();
                                            return 1;
                                        }))
                .then(
                        Commands.literal("dockcheck")
                                .requires(
                                        s ->
                                                s.getSender()
                                                        instanceof
                                                        org.bukkit.command.ConsoleCommandSender)
                                .executes(
                                        ctx -> {
                                            ctx.getSource()
                                                    .getSender()
                                                    .sendMessage(decor.checkMaterials());
                                            return 1;
                                        }));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> regionArg() {
        return support.regionArg();
    }

    private Optional<RegionId> region(CommandContext<CommandSourceStack> ctx) {
        return support.region(ctx);
    }
}
