package wiki.creeper.harbor.boss.dungeon;

import com.mojang.brigadier.Command;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.logic.DungeonPlan;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.core.api.WaypointService;
import wiki.creeper.harbor.npc.api.NpcService;
import wiki.creeper.harbor.season.api.LimitResult;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/** Player commands remain authoritative. The guide never grants entry or consumes a use. */
final class DungeonGuide implements Listener {
    static final String PALACE = "sunken_palace";
    static final List<String> BUTTONS = List.of("palace", "route", "raid", "crew");
    private static final String OWNER = "harbor-boss.dungeon-guide";
    private static final int ROUTE_SECONDS = 180;
    private final DungeonManager mgr;
    private final Map<UUID, Object> loading = new HashMap<>();
    private final Map<UUID, Object> routes = new HashMap<>();

    DungeonGuide(DungeonManager mgr) {
        this.mgr = mgr;
    }

    int open(Player player) {
        if (mgr.api.infra().role() != ServerRole.MAIN) {
            mgr.messages().send(player, "dungeon.guide.unavailable");
            return 0;
        }
        var palace = mgr.definition(PALACE);
        if (palace.isEmpty()) {
            mgr.messages().send(player, "dungeon.cmd.unknown");
            return 0;
        }
        UUID id = player.getUniqueId();
        if (loading.containsKey(id) || mgr.api.players().frozen(id)) return 0;
        Object ticket = new Object();
        loading.put(id, ticket);
        var def = palace.get();
        var day = mgr.api.time().gameDay();
        String key = WeeklyLimitService.requireKey(def.dayKey(day));
        var _ =
                SeasonServices.limits()
                        .remaining(id, key, def.daily())
                        .orTimeout(10, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (count, error) -> {
                                    if (!loading.remove(id, ticket) || !available(player)) return;
                                    if (error != null || count == null) {
                                        mgr.messages().send(player, "dungeon.guide.lookup_failed");
                                    } else if (!day.equals(mgr.api.time().gameDay())) {
                                        open(player);
                                    } else {
                                        show(player, def, count);
                                    }
                                },
                                mgr.tasks.main());
        return Command.SINGLE_SUCCESS;
    }

    private boolean available(Player player) {
        return player.isOnline()
                && !player.isDead()
                && !mgr.api.players().frozen(player.getUniqueId())
                && player.hasPermission("harbor.dungeon");
    }

    private void show(Player player, DungeonDef def, LimitResult count) {
        var msg = mgr.messages();
        var summary =
                msg.get(
                        "dungeon.guide.summary",
                        Placeholder.unparsed("min", String.valueOf(def.partyMin())),
                        Placeholder.unparsed("max", String.valueOf(def.partyMax())),
                        Placeholder.unparsed(
                                "rooms", String.valueOf(DungeonPlan.roll(def, 0).size())),
                        Placeholder.unparsed(
                                "minutes", String.valueOf(Math.ceilDiv(def.timeLimit(), 60))),
                        Placeholder.unparsed("left", String.valueOf(count.remaining())),
                        Placeholder.unparsed("limit", String.valueOf(count.limit())));
        List<Dialogs.Choice> choices =
                BUTTONS.stream()
                        .map(
                                key ->
                                        new Dialogs.Choice(
                                                msg.get("dungeon.guide." + key),
                                                RegionCoordinates.filter(
                                                        mgr.api,
                                                        player,
                                                        msg.get("dungeon.guide." + key + "_tip"))))
                        .toList();
        mgr.api
                .dialogs()
                .onShown(() -> mgr.api.guide(player, GuideTopic.DUNGEON))
                .choose(
                        player,
                        msg.get("dungeon.guide.title"),
                        List.of(summary, msg.get("dungeon.guide.gear")),
                        choices,
                        2,
                        index -> {
                            if (!available(player)) return;
                            switch (BUTTONS.get(index)) {
                                case "palace" -> player.performCommand("던전 입장");
                                case "route" -> navigate(player);
                                case "raid" -> dispatch(player, "harbor.boss", "보스 입장");
                                case "crew" -> dispatch(player, "harbor.party", "동행");
                                default ->
                                        throw new IllegalStateException("Unhandled dungeon button");
                            }
                        });
    }

    private void dispatch(Player player, String permission, String command) {
        if (player.hasPermission(permission)) player.performCommand(command);
        else mgr.messages().send(player, "dungeon.guide.denied");
    }

    /** Prefer the live NPC, including placement overrides. The NPC module is optional. */
    private Optional<Location> jiho() {
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")) {
            var at = NpcLookup.location(mgr);
            if (at.isPresent()) return at;
        }
        return mgr.items.world("harbor_main").map(world -> new Location(world, -43.69, 29, -40.53));
    }

    // Keep optional NPC types out of Bukkit's reflective listener scan.
    private static final class NpcLookup {
        static Optional<Location> location(DungeonManager mgr) {
            return mgr.api
                    .service(NpcService.class)
                    .flatMap(service -> service.location(NpcId.parse("npc/morae")));
        }
    }

    void directions(Audience sender) {
        jiho().ifPresent(at -> coordinates(sender, "dungeon.guide.directions", at));
        mgr.messages().send(sender, "dungeon.guide.equipment");
    }

    private void coordinates(Audience sender, String key, Location at) {
        if (sender instanceof Player p
                && !RegionCoordinates.visited(
                        mgr.api,
                        p.getUniqueId(),
                        wiki.creeper.harbor.common.id.RegionId.parse("region/harbor"))) {
            mgr.messages().send(p, "resident.guide.unvisited");
            return;
        }
        mgr.messages()
                .send(
                        sender,
                        key,
                        Placeholder.unparsed("x", String.valueOf(at.getBlockX())),
                        Placeholder.unparsed("y", String.valueOf(at.getBlockY())),
                        Placeholder.unparsed("z", String.valueOf(at.getBlockZ())));
    }

    private void navigate(Player player) {
        var destination = jiho().filter(at -> player.getWorld().equals(at.getWorld()));
        UUID id = player.getUniqueId();
        if (mgr.parties.busy(id)) {
            mgr.messages().send(player, "dungeon.enter.busy");
            return;
        }
        if (destination.isEmpty()) {
            mgr.messages().send(player, "dungeon.guide.unavailable");
            return;
        }
        Location at = destination.get().clone();
        Object ticket = new Object();
        routes.put(id, ticket);
        coordinates(player, "dungeon.guide.navigating", at);
        refresh(id, ticket, at, ROUTE_SECONDS);
    }

    /** Keep the marker in loaded chunks, even when the destination is several regions away. */
    static Location marker(Location from, Location to) {
        var delta = to.toVector().subtract(from.toVector());
        if (delta.lengthSquared() <= 32 * 32) return to;
        return from.clone().add(delta.normalize().multiply(32));
    }

    private void refresh(UUID id, Object ticket, Location at, int seconds) {
        if (!ticket.equals(routes.get(id))) return;
        Player player = Bukkit.getPlayer(id);
        if (player == null) {
            routes.remove(id);
            return;
        }
        if (!available(player)
                || !player.getWorld().equals(at.getWorld())
                || mgr.parties.busy(id)) {
            clear(player);
            return;
        }
        Location from = BossItems.loc(player);
        if (from.distanceSquared(at) <= 9 || seconds <= 0) {
            clear(player);
            mgr.messages()
                    .send(player, seconds <= 0 ? "dungeon.guide.expired" : "dungeon.guide.arrived");
            return;
        }
        mgr.api
                .waypoints()
                .set(
                        player,
                        OWNER,
                        List.of(
                                new WaypointService.Target(
                                        "morae", marker(from, at), "#79e7df", null, 64)));
        var _ = mgr.tasks.later(20, () -> refresh(id, ticket, at, seconds - 1));
    }

    private void clear(Player player) {
        loading.remove(player.getUniqueId());
        if (routes.remove(player.getUniqueId()) != null) mgr.api.waypoints().clear(player, OWNER);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        clear(event.getPlayer());
    }

    @EventHandler
    public void moved(PlayerChangedWorldEvent event) {
        clear(event.getPlayer());
    }

    @EventHandler
    public void disable(PluginDisableEvent event) {
        if (!event.getPlugin().equals(mgr.plugin)) return;
        for (UUID id : List.copyOf(routes.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) clear(player);
        }
        routes.clear();
        loading.clear();
    }
}
