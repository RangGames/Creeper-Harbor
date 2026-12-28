package wiki.creeper.harbor.fishing.session;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.HarborPanel;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.api.FishEarnings;
import wiki.creeper.harbor.fishing.api.FishingWeather;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.data.DailyCatch;
import wiki.creeper.harbor.fishing.rod.RodMenu;

/**
 * Player commands /낚시 설정, /통발 (docs 20 3.5), /미끼 and /낚싯대 (proposed), split out of {@link
 * FishingCommands}.
 */
final class FishingPlayerCommands {

    private final FishingManager fishing;
    private final HarborApi api;
    private final Tasks tasks;
    private final FishingAdminSubcommands subcommands;
    private final BaitMenu baitMenu;
    private final RodMenu rodMenu;

    FishingPlayerCommands(
            FishingManager fishing,
            HarborApi api,
            Tasks tasks,
            FishingAdminSubcommands subcommands,
            BaitMenu baitMenu,
            RodMenu rodMenu) {
        this.fishing = fishing;
        this.api = api;
        this.tasks = tasks;
        this.subcommands = subcommands;
        this.baitMenu = baitMenu;
        this.rodMenu = rodMenu;
    }

    private void weather(Player player) {
        var messages = api.messages();
        var session = fishing.sessionOf(player);
        var hook = session.hookLoc;
        var resolved = fishing.regionKey(hook == null ? FishingManager.loc(player) : hook);
        if (resolved.isEmpty()) {
            messages.send(player, "fishing.no_region");
            return;
        }
        var key = resolved.get();
        var report = FishingWeather.at(player.getWorld(), key, Instant.now());
        String name =
                api.content()
                        .snapshot()
                        .get(RegionDef.TYPE, key.region().id())
                        .map(RegionDef::name)
                        .orElseGet(() -> api.messages().plainText("world_hud.places.unknown"));
        messages.send(
                player,
                "fishing.forecast.now",
                Placeholder.unparsed("region", name),
                Placeholder.component(
                        "current", messages.get("fishing.forecast." + report.current())));
        if (report.secondsLeft() > 0)
            messages.send(
                    player,
                    "fishing.forecast.next",
                    Placeholder.unparsed("seconds", String.valueOf(report.secondsLeft())),
                    Placeholder.component(
                            "weather", messages.get("fishing.forecast." + report.next())));
        else if (key.storm()) messages.send(player, "fishing.forecast.event");
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("낚시")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(this::openSettings)
                        .then(
                                Commands.literal("날씨")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player p) weather(p);
                                                    return Command.SINGLE_SUCCESS;
                                                }))
                        .then(Commands.literal("설정").executes(this::openSettings))
                        .then(
                                Commands.literal("요약")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player p) {
                                                        summary(p);
                                                    }
                                                    return Command.SINGLE_SUCCESS;
                                                }))
                        .build(),
                "낚시 설정 · 오늘의 어획 요약",
                List.of());
        commands.register(
                Commands.literal("통발")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) {
                                        subcommands.listTraps(p, p.getUniqueId(), p.getName());
                                    }
                                    return Command.SINGLE_SUCCESS;
                                })
                        .build(),
                "내 통발 목록",
                List.of());
        commands.register(
                Commands.literal("미끼")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) {
                                        baitMenu.open(p);
                                    }
                                    return Command.SINGLE_SUCCESS;
                                })
                        .build(),
                "낚시에 쓸 미끼 고르기",
                List.of());
        commands.register(
                Commands.literal("낚싯대")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) {
                                        rodMenu.open(p);
                                    }
                                    return Command.SINGLE_SUCCESS;
                                })
                        .build(),
                "손에 든 낚싯대의 낚싯줄·찌·릴 달기·떼기",
                List.of());
    }

    /**
     * Today's catch summary ("4. Fishing presentation" 1.2 · 1.3 quick action): number of catches,
     * best grade and biggest fish of the day.
     */
    void summary(Player player) {
        MessageService msg = api.messages();
        FishingBalance balance = new FishingBalance(api.content().snapshot().single(Balance.TYPE));
        DailyCatch stored = api.players().get(player).get(FishingManager.COMPONENT).daily();
        DailyCatch today =
                stored == null ? DailyCatch.empty(balance.today()) : stored.asOf(balance.today());
        Component count =
                msg.get(
                        "fishing.summary.count",
                        Placeholder.unparsed("count", String.valueOf(today.catches())));
        Component empty = msg.get("fishing.summary.none");
        Grade best = today.best();
        Component grade =
                best == null
                        ? empty
                        : msg.get(
                                "fishing.summary.best",
                                Placeholder.component(
                                        "grade", msg.get("collection.grade." + best.key())));
        FishId big = today.bigFish();
        Component record =
                big == null
                        ? empty
                        : msg.get(
                                "fishing.summary.biggest",
                                Placeholder.unparsed(
                                        "name",
                                        api.content()
                                                .snapshot()
                                                .get(FishDef.TYPE, big.id())
                                                .map(FishDef::name)
                                                .orElseGet(
                                                        () ->
                                                                api.messages()
                                                                        .plainText(
                                                                                "display_fallback.fish"))),
                                Placeholder.unparsed(
                                        "size", String.format(Locale.ROOT, "%.1f", today.bigCm())));
        Menu menu =
                new Menu(
                        HarborPanel.LOG.title(
                                msg.get("fishing.summary.title")
                                        .append(
                                                Component.text(
                                                        "  ·  " + today.catches() + "마리",
                                                        NamedTextColor.WHITE))),
                        4);
        menu.button(
                10,
                MenuIcons.of(
                        Material.COD,
                        count,
                        List.of(Component.text(today.day().toString(), NamedTextColor.GRAY))),
                null);
        menu.button(
                12,
                MenuIcons.of(
                        Material.NETHER_STAR,
                        Component.text("최고 등급", NamedTextColor.GOLD),
                        List.of(grade)),
                null);
        menu.button(
                14,
                MenuIcons.of(
                        Material.TROPICAL_FISH,
                        Component.text("오늘의 최대어", NamedTextColor.AQUA),
                        List.of(record)),
                null);
        menu.button(
                30,
                MenuIcons.of(Material.FISHING_ROD, msg.get("fishing.settings.title"), List.of()),
                event ->
                        tasks.later(
                                1,
                                () -> {
                                    if (viewing(player, menu)) settings(player);
                                }));
        menu.button(
                32,
                MenuIcons.of(Material.BARRIER, Component.text("닫기", NamedTextColor.RED), List.of()),
                event ->
                        tasks.later(
                                1,
                                () -> {
                                    if (viewing(player, menu)) player.closeInventory();
                                }));
        Optional<FishEarnings> earnings = api.service(FishEarnings.class);
        Component unavailable = Component.text("판매 수익을 확인할 수 없어요", NamedTextColor.GRAY);
        menu.button(
                16,
                MenuIcons.of(
                        Material.GOLD_INGOT,
                        earnings.isPresent() ? Component.text("판매 수익 조회 중…") : unavailable,
                        List.of()),
                null);
        menu.open(player);
        if (earnings.isEmpty()) return;
        Instant since = today.day().atStartOfDay(balance.dailyZone()).toInstant();
        var _ =
                earnings.get()
                        .fishSales(player.getUniqueId(), since)
                        .handleAsync(
                                (gold, error) -> {
                                    if (viewing(player, menu)) {
                                        Component amount =
                                                error == null && gold != null
                                                        ? msg.get(
                                                                "fishing.summary.earnings",
                                                                Placeholder.unparsed(
                                                                        "gold",
                                                                        String.format(
                                                                                Locale.ROOT,
                                                                                "%,d",
                                                                                gold)))
                                                        : unavailable;
                                        menu.button(
                                                16,
                                                MenuIcons.of(
                                                        Material.GOLD_INGOT, amount, List.of()),
                                                null);
                                    }
                                    return null;
                                },
                                tasks.main());
    }

    private static boolean viewing(Player player, Menu menu) {
        return player.isOnline()
                && menu.equals(player.getOpenInventory().getTopInventory().getHolder(false));
    }

    /**
     * Settings chest (proposed, was a Dialog): the three settings centred in the middle row (click
     * one to change it; the menu redraws) and the link to the graphics settings in the bottom row.
     */
    private int openSettings(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().getExecutor() instanceof Player p) settings(p);
        return Command.SINGLE_SUCCESS;
    }

    private void settings(Player player) {
        FishingSettings s = FishingSettings.of(api.flags(), player.getUniqueId());
        MessageService msg = api.messages();
        Menu menu = new Menu(msg.get("fishing.settings.title"), 3);
        menu.band(0).band(2);
        menu.selected(13, s.dialog());
        menu.selected(15, s.intensity() > 0);
        menu.button(
                11,
                MenuIcons.of(
                        s.lookMode() ? Material.SPYGLASS : Material.LEATHER_BOOTS,
                        msg.get(
                                s.lookMode()
                                        ? "fishing.settings.direction_look"
                                        : "fishing.settings.direction_move"),
                        List.of(
                                msg.get("fishing.settings.direction_tip"),
                                Component.empty(),
                                msg.get("fishing.settings.click"))),
                e -> save(player, new FishingSettings(!s.lookMode(), s.dialog(), s.intensity())));
        menu.button(
                13,
                MenuIcons.toggle(
                        s.dialog(),
                        msg.get(
                                s.dialog()
                                        ? "fishing.settings.dialog_on"
                                        : "fishing.settings.dialog_off"),
                        List.of(
                                msg.get("fishing.settings.dialog_tip"),
                                Component.empty(),
                                msg.get("fishing.settings.click"))),
                e -> save(player, new FishingSettings(s.lookMode(), !s.dialog(), s.intensity())));
        menu.button(
                15,
                MenuIcons.of(
                        s.intensity() == 0
                                ? Material.REDSTONE_TORCH
                                : s.intensity() == 1 ? Material.TORCH : Material.GLOWSTONE,
                        msg.get(
                                s.intensity() == 0
                                        ? "inventory_ui.intensity_off"
                                        : "fishing.settings.intensity_" + s.intensity()),
                        List.of(
                                msg.get("fishing.settings.intensity_tip"),
                                Component.empty(),
                                msg.get("fishing.settings.click"))),
                e ->
                        save(
                                player,
                                new FishingSettings(
                                        s.lookMode(), s.dialog(), (s.intensity() + 2) % 3)));
        menu.button(
                22,
                MenuIcons.of(
                        Material.ENDER_EYE,
                        msg.get("fishing.settings.graphics_link"),
                        List.of(msg.get("fishing.settings.graphics_link_tip"))),
                e -> {
                    player.closeInventory();
                    player.performCommand("설정 쉐이더");
                });
        menu.open(player);
    }

    private void save(Player player, FishingSettings next) {
        var _ =
                FishingSettings.save(api.flags(), player.getUniqueId(), next)
                        .thenRunAsync(
                                () -> {
                                    if (Menu.anyOpen(player)) {
                                        settings(player);
                                    }
                                },
                                tasks.main());
    }
}
