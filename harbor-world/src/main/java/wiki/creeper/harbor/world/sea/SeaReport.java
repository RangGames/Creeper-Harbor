package wiki.creeper.harbor.world.sea;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.fishing.api.event.FishingCastEvent;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.FishingSpot;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.spot.SpotManager;

public final class SeaReport implements Listener {
    private final WorldKit kit;
    private final SeaGuide guide;
    private final RegionManager regions;
    private final SeaEventManager events;
    private final SpotManager spots;
    private final VoyageGuide voyage;
    private final Map<UUID, Instant> hints = new HashMap<>();
    private @Nullable CompletableFuture<List<EventCalendar.Entry>> pending;

    public SeaReport(
            WorldKit kit,
            RegionManager regions,
            SeaEventManager events,
            SpotManager spots,
            VoyageGuide voyage) {
        this.kit = kit;
        this.guide = new SeaGuide(kit);
        this.regions = regions;
        this.events = events;
        this.spots = spots;
        this.voyage = voyage;
        Bukkit.getPluginManager().registerEvents(this, kit.plugin());
        var _ = kit.tasks().timer(100, 100, this::nearby);
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("해상이벤트")
                        .executes(
                                ctx -> {
                                    report(ctx.getSource().getSender());
                                    return 1;
                                })
                        .build(),
                "해상 이벤트 현황과 일정",
                List.of("해상"));
        commands.register(
                Commands.literal("어장")
                        .executes(ctx -> banks(ctx.getSource().getSender(), null))
                        .then(
                                Commands.argument("target", StringArgumentType.word())
                                        .executes(
                                                ctx ->
                                                        banks(
                                                                ctx.getSource().getSender(),
                                                                StringArgumentType.getString(
                                                                        ctx, "target"))))
                        .build(),
                "물고기 떼 위치와 길 안내",
                List.of("물고기떼"));
    }

    private void report(CommandSender sender) {
        var now = Instant.now();
        var active = events.active();
        if (active.isEmpty()) sender.sendMessage(guide.msg("empty"));
        for (var e : active) {
            sender.sendMessage(guide.notice(sender, e, "live"));
            if (!e.fishEffects().isEmpty()
                    && !kit.api()
                            .service(FishingService.class)
                            .map(f -> f.activeSeaEvents().contains(e.runId()))
                            .orElse(false)) sender.sendMessage(guide.msg("syncing"));
        }
        for (var e : events.upcoming()) sender.sendMessage(guide.notice(sender, e, "warn"));
        var today = LocalDate.now(kit.api().time().zone());
        var future = pending;
        if (future == null || future.isDone()) {
            future = EventCalendarMenu.load(kit, today, today.plusDays(15));
            pending = future;
        }
        var _ =
                future.whenCompleteAsync(
                        (entries, error) -> {
                            if (sender instanceof Player p && !p.isOnline()) return;
                            if (error != null) {
                                kit.log().warn("Sea schedule lookup failed", error);
                                sender.sendMessage(guide.msg("unavailable"));
                            } else {
                                entries.stream()
                                        .filter(
                                                e ->
                                                        e.start().isAfter(now)
                                                                && e.state().equals("FORECAST"))
                                        .findFirst()
                                        .ifPresent(
                                                e ->
                                                        sender.sendMessage(
                                                                guide.line(
                                                                        "next",
                                                                        e.def().name(),
                                                                        e.region(),
                                                                        e.start())));
                                entries.stream()
                                        .filter(
                                                e ->
                                                        e.state().equals("ENDED")
                                                                && !e.end().isAfter(now))
                                        .max(Comparator.comparing(EventCalendar.Entry::end))
                                        .ifPresent(
                                                e ->
                                                        sender.sendMessage(
                                                                guide.line(
                                                                        "recent",
                                                                        e.def().name(),
                                                                        e.region(),
                                                                        e.end())));
                            }
                            long count =
                                    sender instanceof Player p
                                            ? visible(p).size()
                                            : spots.all().stream()
                                                    .filter(s -> SeaGuide.visible(s, Instant.now()))
                                                    .count();
                            sender.sendMessage(
                                    guide.msg("link")
                                            .clickEvent(CommandClicks.run("/항해지도"))
                                            .append(
                                                    guide.msg(
                                                                    "banks",
                                                                    unparsed(
                                                                            "count",
                                                                            Long.toString(count)))
                                                            .clickEvent(CommandClicks.run("/어장")))
                                            .append(
                                                    guide.msg("calendar")
                                                            .clickEvent(CommandClicks.run("/달력"))));
                        },
                        kit.tasks().main());
    }

    private List<FishingSpot> visible(Player player) {
        var at = WorldKit.loc(player);
        var now = Instant.now();
        return regions.entryAt(at).stream()
                .flatMap(r -> spots.spots(r.id()).stream())
                .filter(s -> SeaGuide.visible(s, now))
                .sorted(Comparator.comparingDouble(s -> s.distanceSquared(at.getX(), at.getZ())))
                .toList();
    }

    private Component label(FishingSpot s) {
        return kit.api().messages().get("world.atlas.bank" + s.kind());
    }

    static String token(FishingSpot s) {
        return Integer.toUnsignedString(s.hashCode(), 36) + "_" + s.movesAt().getEpochSecond();
    }

    private static final int PAGE_SIZE = 5;

    static int pageIndex(String target, int pages) {
        try {
            return Math.clamp(Integer.parseInt(target.substring(5)), 1, pages) - 1;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Component pageLink(String text, int page) {
        return Component.text(text, net.kyori.adventure.text.format.NamedTextColor.AQUA)
                .clickEvent(CommandClicks.run("/어장 page-" + page));
    }

    private int banks(CommandSender sender, @Nullable String target) {
        if (!(sender instanceof Player p)) {
            var now = Instant.now();
            for (var region : kit.index().regions()) {
                long count =
                        spots.spots(region.id()).stream()
                                .filter(s -> SeaGuide.visible(s, now))
                                .count();
                if (count > 0)
                    sender.sendMessage(
                            guide.where(region.id())
                                    .appendSpace()
                                    .append(
                                            guide.msg(
                                                    "banks",
                                                    unparsed("count", Long.toString(count)))));
            }
            return 1;
        }
        var list = visible(p);
        int pages = Math.max(1, Math.ceilDiv(list.size(), PAGE_SIZE));
        int page = 0;
        if (target != null && target.startsWith("page-")) {
            page = pageIndex(target, pages);
        } else if (target != null) {
            for (var s : list)
                if (token(s).equals(target)) {
                    var region = kit.index().get(s.region()).orElseThrow();
                    voyage.school(p, region, s, label(s), spots);
                    p.sendMessage(guide.radius());
                    return 1;
                }
            kit.send(p, "world.atlas.moved");
        }
        if (list.isEmpty()) {
            p.sendMessage(guide.msg("none"));
            return 1;
        }
        p.sendMessage(
                guide.msg("nearby", component("where", guide.where(list.getFirst().region()))));
        p.sendMessage(guide.radius());
        int start = page * PAGE_SIZE;
        for (var s : list.subList(start, Math.min(start + PAGE_SIZE, list.size())))
            p.sendMessage(
                    Component.empty()
                            .append(label(s))
                            .appendSpace()
                            .append(
                                    regions.hasVisited(p.getUniqueId(), s.region())
                                            ? guide.position(p, s)
                                            : kit.api().messages().get("resident.guide.locked"))
                            .clickEvent(CommandClicks.run("/어장 " + token(s))));
        if (pages > 1) {
            Component nav = Component.text("어장 " + list.size() + "곳 · " + (page + 1) + "/" + pages);
            if (page > 0) nav = Component.empty().append(pageLink("[이전] ", page)).append(nav);
            if (page + 1 < pages) nav = nav.append(pageLink(" [다음]", page + 2));
            p.sendMessage(nav);
        }
        return 1;
    }

    private void nearby() {
        var now = Instant.now();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (now.isBefore(hints.getOrDefault(p.getUniqueId(), Instant.EPOCH))) continue;
            var at = WorldKit.loc(p);
            if (visible(p).stream()
                    .anyMatch(s -> s.distanceSquared(at.getX(), at.getZ()) <= 32 * 32)) {
                p.sendMessage(guide.msg("hint").clickEvent(CommandClicks.run("/어장")));
                hints.put(p.getUniqueId(), now.plusSeconds(900));
            }
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        hints.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void cast(FishingCastEvent e) {
        if (!e.school()) return;
        var p = e.getPlayer();
        spots.spotNear(p, e.hook(), kit.balance().spotRadius())
                .ifPresent(s -> kit.actionBar(p, "sea_guide.applied", component("bank", label(s))));
    }
}
