package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceAction;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceRequest;
import wiki.creeper.harbor.common.proxy.ProxyMessages.MaintenanceResult;
import wiki.creeper.harbor.common.redis.MessageBus;

/**
 * Maintenance switch over Redis (proposed): backends (Season transition, Harbor-Web, backend admin
 * tools via Core ProxyBridge) send {@link MaintenanceRequest} on harbor:proxy and get a {@link
 * MaintenanceResult} back on harbor:proxy:&lt;origin&gt;. Same effect as /hp maintenance.
 *
 * <p>Trust: only servers on the private Redis can publish, and the sender checks the caller's
 * permission first. When the actor is a player connected to this proxy, the proxy checks
 * harbor.admin.proxy.maintenance again and refuses without it. Every switch goes to admin_log
 * (admin = actor UUID or "backend:&lt;origin&gt;") and is announced to staff.
 */
final class MaintenanceApi {

    /** Longest countdown accepted (one day). */
    private static final int MAX_MINUTES = 24 * 60;

    private static final int MAX_REASON = 100;

    /** Raw admin_log writer (admin ID, action, target, detail). */
    interface AuditLog {
        void record(String adminId, String action, String target, String detail);
    }

    private final Object plugin;
    private final ProxyServer proxy;
    private final MaintenanceService maintenance;
    private final MessageBus bus;
    private final ProxyText text;
    private final AuditLog audit;
    private final Logger log;

    MaintenanceApi(
            Object plugin,
            ProxyServer proxy,
            MaintenanceService maintenance,
            MessageBus bus,
            ProxyText text,
            AuditLog audit,
            Logger log) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.maintenance = maintenance;
        this.bus = bus;
        this.text = text;
        this.audit = audit;
        this.log = log;
    }

    void start() {
        // Off the Lettuce event loop: the switch does blocking Redis calls
        bus.subscribe(
                ProxyMessages.toProxy(MaintenanceRequest.class),
                envelope -> {
                    var _ =
                            proxy.getScheduler()
                                    .buildTask(plugin, () -> handle(envelope.payload()))
                                    .schedule();
                });
    }

    private void handle(MaintenanceRequest req) {
        String error = check(req);
        if (error.isEmpty() && req.action() != MaintenanceAction.STATUS) {
            try {
                apply(req);
            } catch (RuntimeException e) {
                log.warn("점검 전환 실패 ({}): {}", req.origin(), String.valueOf(e.getMessage()));
                error = "redis";
            }
        }
        MaintenanceService.State s = maintenance.state();
        bus.publish(
                ProxyMessages.toServer(req.origin(), MaintenanceResult.class),
                new MaintenanceResult(
                        req.requestId(),
                        error.isEmpty(),
                        error,
                        s.on(),
                        s.reason(),
                        s.until(),
                        s.bypass()));
    }

    /** Empty when the request may run, otherwise the error code. */
    private String check(MaintenanceRequest req) {
        if (req.action() == null || req.origin().isBlank() || req.requestId().isBlank()) {
            return "invalid";
        }
        if (req.action() == MaintenanceAction.ON
                && (req.minutes() < -1
                        || req.minutes() > MAX_MINUTES
                        || req.reason().isBlank()
                        || req.reason().length() > MAX_REASON)) {
            return "invalid";
        }
        UUID actor = req.actor();
        if (actor != null && req.action() != MaintenanceAction.STATUS) {
            Optional<Player> online = proxy.getPlayer(actor);
            if (online.isPresent() && !online.get().hasPermission(ProxyPerms.MAINTENANCE)) {
                log.warn(
                        "점검 전환 거부: {}({})에게 {} 권한이 없습니다 (요청 서버 {})",
                        req.actorName(),
                        actor,
                        ProxyPerms.MAINTENANCE,
                        req.origin());
                return "permission";
            }
        }
        return "";
    }

    private void apply(MaintenanceRequest req) {
        UUID actor = req.actor();
        String adminId = actor != null ? actor.toString() : "backend:" + req.origin();
        List<UUID> bypass = req.bypass() == null ? List.of() : req.bypass();
        if (req.action() == MaintenanceAction.ON) {
            maintenance.turnOn(req.minutes(), req.reason(), bypass);
            String length = req.minutes() < 0 ? "무기한" : req.minutes() + "분";
            audit.record(
                    adminId,
                    "maintenance.on",
                    "",
                    length
                            + " "
                            + req.reason()
                            + " (via "
                            + req.origin()
                            + "/"
                            + req.actorName()
                            + ", bypass +"
                            + bypass.size()
                            + ")");
        } else {
            maintenance.turnOff();
            audit.record(
                    adminId,
                    "maintenance.off",
                    "",
                    "(via " + req.origin() + "/" + req.actorName() + ")");
        }
        log.info(
                "점검 {}: {}({})의 요청 · {}",
                req.action(),
                req.actorName(),
                req.origin(),
                req.reason());
        text.notifyStaff(
                proxy,
                ProxyPerms.MAINTENANCE,
                text.get(
                        "maintenance.remote",
                        Placeholder.unparsed("actor", req.actorName()),
                        Placeholder.unparsed("server", req.origin()),
                        Placeholder.unparsed("state", req.action().name()),
                        Placeholder.unparsed("reason", req.reason())));
    }
}
