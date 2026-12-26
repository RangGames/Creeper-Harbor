package wiki.creeper.harbor.boss.instance;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.data.BossProfile;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.instance.InstanceManager.SlotOffer;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MoveResult;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/** One exit per player. A Redis publish count never substitutes for the selected host's receipt. */
final class RaidTransfer {
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final BossItems items;
    private final EncounterManager encounters;
    private final Map<UUID, String> moving = new HashMap<>();
    final RaidReceipts receipts = new RaidReceipts();

    RaidTransfer(
            HarborApi api, Tasks tasks, Logger log, BossItems items, EncounterManager encounters) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.items = items;
        this.encounters = encounters;
    }

    boolean pending(UUID id) {
        return moving.containsKey(id);
    }

    void move(List<UUID> roster, SlotOffer offer, BooleanSupplier stillValid) {
        if (roster.isEmpty() || roster.stream().anyMatch(this::pending)) return;
        String request = offer.requestId();
        String server = api.infra().serverId();
        Map<UUID, BossProfile.ReturnPoint> points = new HashMap<>();
        for (UUID id : roster) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || api.players().frozen(id)) return;
            Location at = BossItems.loc(p);
            points.put(
                    id,
                    new BossProfile.ReturnPoint(
                            server,
                            items.worldId(at.getWorld()),
                            at.getX(),
                            at.getY(),
                            at.getZ(),
                            at.getYaw(),
                            at.getPitch()));
        }
        points.forEach(
                (id, point) -> {
                    moving.put(id, request);
                    var hp = api.players().get(id).orElseThrow();
                    hp.set(
                            EncounterManager.PROFILE,
                            hp.get(EncounterManager.PROFILE).withReturn(point));
                });
        // Core serializes component saves with the player's other queued writes and handoff.
        var saves =
                roster.stream().map(api.players()::saveNow).toArray(CompletableFuture<?>[]::new);
        var _ =
                CompletableFuture.allOf(saves)
                        .orTimeout(10, TimeUnit.SECONDS)
                        .thenComposeAsync(
                                _ -> {
                                    if (!stillValid.getAsBoolean())
                                        throw new IllegalStateException(
                                                "Party changed during save");
                                    return confirm(offer);
                                },
                                tasks.main())
                        .thenComposeAsync(
                                _ -> {
                                    if (!stillValid.getAsBoolean())
                                        throw new IllegalStateException(
                                                "Party changed before departure");
                                    if (offer.server().equals(server))
                                        return CompletableFuture.completedFuture(
                                                new MoveResult(
                                                        request, roster.getFirst(), true, ""));
                                    return api.proxy()
                                            .requestInstance(roster, offer.server(), request)
                                            .orTimeout(40, TimeUnit.SECONDS);
                                },
                                tasks.main())
                        .whenCompleteAsync(
                                (result, error) -> {
                                    roster.forEach(id -> moving.remove(id, request));
                                    if (error == null && result != null && result.ok()) return;
                                    api.bus()
                                            .publish(
                                                    InstanceManager.CANCEL,
                                                    new InstanceManager.SlotCancel(request));
                                    log.warn(
                                            "인스턴스 이동 실패 {}: {}",
                                            request,
                                            error != null
                                                    ? String.valueOf(error.getMessage())
                                                    : String.valueOf(result));
                                    points.forEach(this::cancel);
                                },
                                tasks.main());
    }

    private CompletableFuture<Void> confirm(SlotOffer offer) {
        String request = offer.requestId();
        var receipt = receipts.expect(offer);
        var _ =
                tasks.later(
                        100,
                        () ->
                                receipts.reject(
                                        request,
                                        new IllegalStateException("Host did not acknowledge")));
        var _ =
                api.bus()
                        .publishChecked(
                                InstanceManager.CONFIRM,
                                new InstanceManager.SlotConfirm(request, offer.server()))
                        .whenCompleteAsync(
                                (_, err) -> {
                                    if (err != null) receipts.reject(request, err);
                                },
                                tasks.main());
        return receipt;
    }

    /** On a partial failure the destination will return members that already crossed the proxy. */
    private void cancel(UUID id, BossProfile.ReturnPoint expected) {
        var p = Bukkit.getPlayer(id);
        if (p == null || !p.isOnline() || api.players().frozen(id)) return;
        api.messages().send(p, "boss.instance.move_failed");
        var hp = api.players().get(id);
        if (hp.isEmpty() || !expected.equals(hp.get().get(EncounterManager.PROFILE).returnPoint()))
            return;
        if (p.getWorld().getName().equals(RaidScenery.WORLD)) {
            encounters.returnFromRaid(p);
        } else {
            hp.get()
                    .set(
                            EncounterManager.PROFILE,
                            hp.get().get(EncounterManager.PROFILE).withReturn(null));
            api.players().saveSoon(id);
        }
    }

    /** Keep the original session as the retry target. Never eject a new party or a later login. */
    void sendHome(Player p, @Nullable String origin, int attempt) {
        UUID id = p.getUniqueId();
        if (!p.isOnline()
                || encounters.inEncounter(id)
                || encounters.transferring(id)
                || api.players().frozen(id)) return;
        var move =
                origin == null
                        ? api.proxy().requestLobby(id, "boss_return")
                        : api.proxy().requestMove(id, origin, "boss_return");
        var _ =
                move.orTimeout(20, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (r, err) -> {
                                    if (!p.isOnline() || (err == null && r != null && r.ok()))
                                        return;
                                    if (attempt < 2) {
                                        var _ =
                                                tasks.later(
                                                        40L * (attempt + 1),
                                                        () -> sendHome(p, origin, attempt + 1));
                                    } else if (origin != null) {
                                        returnLobby(p);
                                    } else {
                                        log.warn("레이드 귀환 실패 · {}", id);
                                        api.messages().send(p, "boss.instance.move_failed");
                                    }
                                },
                                tasks.main());
    }

    private void returnLobby(Player p) {
        UUID id = p.getUniqueId();
        var _ =
                tasks.async(() -> api.redis().sync().del(InstanceManager.REJOIN_PREFIX + id))
                        .whenCompleteAsync((_, err) -> sendHome(p, null, 0), tasks.main());
    }

    /** A late arrival on a dedicated host must not be stranded, even without a profile. */
    void returnLate(Player player) {
        UUID id = player.getUniqueId();
        if (!player.isOnline() || api.players().frozen(id) || encounters.inEncounter(id)) return;
        var hp = api.players().get(id);
        BossProfile.ReturnPoint point =
                hp.isEmpty() ? null : hp.get().get(EncounterManager.PROFILE).returnPoint();
        // Staff may inspect the dedicated world without a reservation or a saved return point.
        if (point == null && player.hasPermission("harbor.admin.boss.debug")) return;
        api.messages().send(player, "boss.instance.move_failed");
        if (point == null || point.server().equals(api.infra().serverId())) returnLobby(player);
        else sendHome(player, point.server(), 0);
    }
}
