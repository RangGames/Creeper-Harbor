package wiki.creeper.harbor.world.sea;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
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

    private List<Component> live(CommandSender viewer) {
        var body = new ArrayList<Component>();
        var active = events.active();
        if (active.isEmpty()) body.add(guide.msg("empty"));
        for (var e : active) {
            body.add(guide.notice(viewer, e, "live").clickEvent(null));
            if (!e.fishEffects().isEmpty()
                    && !kit.api()
                            .service(FishingService.class)
                            .map(f -> f.activeSeaEvents().contains(e.runId()))
                            .orElse(false)) body.add(guide.msg("syncing"));
        }
        for (var e : events.upcoming()) body.add(guide.notice(viewer, e, "warn").clickEvent(null));
        return body;
    }

    private void report(CommandSender sender) {
        BooleanSupplier current =
                sender instanceof Player p ? kit.api().dialogs().reserve(p) : () -> true;
        if (!(sender instanceof Player)) live(sender).forEach(sender::sendMessage);
        var today = LocalDate.now(kit.api().time().zone());
        var future = pending;
        if (future == null || future.isDone()) {
            future = EventCalendarMenu.load(kit, today, today.plusDays(15));
            pending = future;
        }
        var _ =
                future.whenCompleteAsync(
                        (entries, error) -> {
                            if (!current.getAsBoolean()
                                    || (sender instanceof Player p && p.isDead())) return;
                            var now = Instant.now();
                            List<Component> body =
                                    sender instanceof Player ? live(sender) : new ArrayList<>();
                            if (error != null) {
                                kit.log().warn("Sea schedule lookup failed", error);
                                body.add(guide.msg("unavailable"));
                            } else {
                                entries.stream()
                                        .filter(
                                                e ->
                                                        e.start().isAfter(now)
                                                                && e.state().equals("FORECAST"))
                                        .findFirst()
                                        .ifPresent(
                                                e ->
                                                        body.add(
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
                                                        body.add(
                                                                guide.line(
                                                                        "recent",
                                                                        e.def().name(),
                                                                        e.region(),
                                                                        e.end())));
                            }
                            if (sender instanceof Player player) {
                                var messages = kit.api().messages();
                                var menu = new DialogMenu(kit.api(), player).guide(GuideTopic.SEA);
                                menu.add(
                                        messages.get(
                                                "world_menu.banks",
                                                unparsed(
                                                        "count",
                                                        Integer.toString(visible(player).size()))),
                                        () -> banks(player, null));
                                map(menu, player);
                                menu.add(
                                        messages.get("world_menu.calendar"),
                                        () -> player.performCommand("달력"));
                                menu.add(messages.get("world_menu.refresh"), () -> report(player));
                                menu.show(messages.get("world_menu.sea"), body, 2);
                                return;
                            }
                            body.forEach(sender::sendMessage);
                            long count =
                                    spots.all().stream()
                                            .filter(s -> SeaGuide.visible(s, now))
                                            .count();
                            sender.sendMessage(
                                    guide.msg("link")
                                            .append(
                                                    guide.msg(
                                                            "banks",
                                                            unparsed(
                                                                    "count", Long.toString(count))))
                                            .append(guide.msg("calendar")));
                        },
                        kit.tasks().main());
    }

    private void map(DialogMenu menu, Player player) {
        if (player.hasPermission("harbor.world.travel"))
            menu.add(
                    kit.api().messages().get("world_menu.map"),
                    () -> player.performCommand("항해지도"));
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

    /** A dialog row is bound to the displayed school, never its index in the distance order. */
    static Optional<FishingSpot> selected(
            List<FishingSpot> visible, String token, @Nullable FishingSpot shown) {
        var matches =
                visible.stream()
                        .filter(
                                spot ->
                                        (shown == null || spot.equals(shown))
                                                && token(spot).equals(token))
                        .limit(2)
                        .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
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
        if (p.isDead() || kit.api().players().frozen(p.getUniqueId())) return 0;
        var list = visible(p);
        int pages = Math.max(1, Math.ceilDiv(list.size(), PAGE_SIZE));
        if (target != null && !target.startsWith("page-")) {
            choose(p, list, target, null, 0);
        } else {
            showBanks(p, list, target == null ? 0 : pageIndex(target, pages), false);
        }
        return 1;
    }

    private void choose(
            Player player,
            List<FishingSpot> list,
            String target,
            @Nullable FishingSpot shown,
            int page) {
        if (player.isDead() || kit.api().players().frozen(player.getUniqueId())) return;
        var spot = selected(list, target, shown).orElse(null);
        var region = spot == null ? null : kit.index().get(spot.region()).orElse(null);
        if (spot == null || region == null) {
            showBanks(player, list, page, true);
            return;
        }
        voyage.school(player, region, spot, label(spot), spots);
        player.sendMessage(guide.radius());
    }

    private void showBanks(Player p, List<FishingSpot> list, int requested, boolean moved) {
        var messages = kit.api().messages();
        var menu = new DialogMenu(kit.api(), p).guide(GuideTopic.SCHOOLS);
        var body = new ArrayList<Component>();
        var page = DialogPage.of(list, requested, PAGE_SIZE);
        if (moved) body.add(messages.get("world_menu.moved"));
        if (list.isEmpty()) {
            body.add(guide.msg("none"));
        } else {
            body.add(
                    guide.msg("nearby", component("where", guide.where(list.getFirst().region()))));
            body.add(guide.radius());
            for (var spot : page.items()) {
                boolean visited = regions.hasVisited(p.getUniqueId(), spot.region());
                var name = label(spot);
                var at = WorldKit.loc(p);
                var heading =
                        visited
                                ? Component.text(
                                        SeaGuide.bearing(
                                                spot.x() - at.getX(), spot.z() - at.getZ()))
                                : messages.get("resident.guide.locked");
                var position = visited ? guide.position(p, spot) : heading;
                menu.add(
                        name.appendSpace().append(heading),
                        name.appendNewline()
                                .append(position)
                                .appendNewline()
                                .append(messages.get("world_menu.guide"))
                                .appendNewline()
                                .append(guide.radius()),
                        () -> choose(p, visible(p), token(spot), spot, page.index()));
            }
            page.navigation(menu, messages, index -> showBanks(p, visible(p), index, false));
        }
        menu.add(
                messages.get("world_menu.refresh"),
                () -> showBanks(p, visible(p), page.index(), false));
        map(menu, p);
        menu.add(messages.get("world_menu.sea"), () -> report(p));
        var heading =
                messages.get("world_menu.banks", unparsed("count", Integer.toString(list.size())));
        menu.show(page.title(messages, heading), body, 2);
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
