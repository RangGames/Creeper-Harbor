package wiki.creeper.harbor.fishing.session;

import com.mojang.brigadier.Command;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.api.FishEarnings;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.data.DailyCatch;
import wiki.creeper.harbor.fishing.rod.RodMenu;

/**
 * Player commands /낚시 설정, /통발 (docs 20 3.5), /미끼 and /낚싯대 (proposed), split out of {@link
 * FishingCommands}.
 */
final class FishingPlayerCommands {

    private final HarborApi api;
    private final Tasks tasks;
    private final FishingAdminSubcommands subcommands;
    private final BaitMenu baitMenu;
    private final RodMenu rodMenu;

    FishingPlayerCommands(
            HarborApi api,
            Tasks tasks,
            FishingAdminSubcommands subcommands,
            BaitMenu baitMenu,
            RodMenu rodMenu) {
        this.api = api;
        this.tasks = tasks;
        this.subcommands = subcommands;
        this.baitMenu = baitMenu;
        this.rodMenu = rodMenu;
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("낚시")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .then(
                                Commands.literal("설정")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player p) {
                                                        settings(p);
                                                    }
                                                    return Command.SINGLE_SUCCESS;
                                                }))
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
        List<Component> body = new ArrayList<>();
        body.add(
                msg.get(
                        "fishing.summary.count",
                        Placeholder.unparsed("count", String.valueOf(today.catches()))));
        Grade best = today.best();
        if (best != null) {
            body.add(
                    msg.get(
                            "fishing.summary.best",
                            Placeholder.component(
                                    "grade", msg.get("collection.grade." + best.key()))));
        }
        FishId big = today.bigFish();
        if (big != null) {
            String name =
                    api.content()
                            .snapshot()
                            .get(FishDef.TYPE, big.id())
                            .map(FishDef::name)
                            .orElse(big.toString());
            body.add(
                    msg.get(
                            "fishing.summary.biggest",
                            Placeholder.unparsed("name", name),
                            Placeholder.unparsed(
                                    "size", String.format(Locale.ROOT, "%.1f", today.bigCm()))));
        }
        if (today.catches() == 0) {
            body.add(msg.get("fishing.summary.none"));
        }
        // Fish sale earnings from Economy (ledger, async); left out without Economy or on error
        Optional<FishEarnings> earnings = api.service(FishEarnings.class);
        if (earnings.isEmpty()) {
            api.dialogs().notice(player, msg.get("fishing.summary.title"), body);
            return;
        }
        Instant since = today.day().atStartOfDay(balance.dailyZone()).toInstant();
        var _ =
                earnings.get()
                        .fishSales(player.getUniqueId(), since)
                        .handleAsync(
                                (gold, error) -> {
                                    if (!player.isOnline()) {
                                        return null;
                                    }
                                    if (error == null && gold != null) {
                                        body.add(
                                                msg.get(
                                                        "fishing.summary.earnings",
                                                        Placeholder.unparsed(
                                                                "gold",
                                                                String.format(
                                                                        Locale.ROOT,
                                                                        "%,d",
                                                                        gold))));
                                    }
                                    api.dialogs()
                                            .notice(player, msg.get("fishing.summary.title"), body);
                                    return null;
                                },
                                tasks.main());
    }

    /**
     * Settings chest (proposed, was a Dialog): the three settings centred in the middle row (click
     * one to change it; the menu redraws) and the link to the graphics settings in the bottom row.
     */
    private void settings(Player player) {
        FishingSettings s = FishingSettings.of(api.flags(), player.getUniqueId());
        MessageService msg = api.messages();
        Menu menu = new Menu(msg.get("fishing.settings.title"), 3);
        menu.band(0).band(2);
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
                        msg.get("fishing.settings.intensity_" + s.intensity()),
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
                    player.performCommand("설정");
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
