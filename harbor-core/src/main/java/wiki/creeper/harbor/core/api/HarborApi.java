package wiki.creeper.harbor.core.api;

import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.WriteBehindQueue;
import wiki.creeper.harbor.common.redis.DistributedLock;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.time.HarborTime;

/** The set of services Core provides to other modules. */
public interface HarborApi {

    ContentService content();

    /** Report a successful player-initiated activity on the main thread. */
    default void guide(Player player, GuideTopic topic) {
        service(ContentGuides.class).ifPresent(guides -> guides.used(player, topic));
    }

    PlayerService players();

    ItemService items();

    CurrencyService currency();

    ModifierService modifiers();

    MessageService messages();

    FlagService flags();

    Ui ui();

    Dialogs dialogs();

    ProxyBridge proxy();

    /** Per-player world border arbitration. */
    WorldBorderService worldBorders();

    /** Display rig playback ('16. Plugin design' 5.10). */
    RigService rigs();

    /** Furniture and custom blocks (proposed). */
    FurnitureService furniture();

    /** Admin action audit log for actions without a command sender (Skript, integrations). */
    AdminLogService adminLog();

    InfraConfig infra();

    HarborTime time();

    Database database();

    WriteBehindQueue writeBehind();

    MessageBus bus();

    DistributedLock locks();

    /**
     * Redis key/value access (caches, instance assignment, reconnect keys). This is I/O, so don't
     * call it on the main thread.
     */
    Redis redis();

    /**
     * Services registered by other modules (Bukkit ServicesManager). Services of
     * optional-dependency modules may be absent, hence Optional. Look them up after the module is
     * enabled (after the other module's enable).
     */
    default <T> Optional<T> service(Class<T> type) {
        return Optional.ofNullable(Bukkit.getServicesManager().load(type));
    }

    /**
     * Publishes external integration events (webhooks, REST, Harbor-Web). Always present while Core
     * is enabled.
     */
    default ExternalEvents events() {
        return service(ExternalEvents.class).orElse(ExternalEvents.NOOP);
    }

    /** Player activity log (proposed). Always present while Core is enabled. */
    default PlayerLogService playerLog() {
        return service(PlayerLogService.class).orElse(PlayerLogService.NOOP);
    }

    /** Locator bar waypoints (proposed). Always present while Core is enabled. */
    default WaypointService waypoints() {
        return service(WaypointService.class).orElse(WaypointService.NOOP);
    }

    /** Shared shader presentation (proposed). Always present while Core is enabled. */
    default FxService fx() {
        return service(FxService.class).orElse(FxService.NOOP);
    }

    /** Extra chat line format tags (proposed). Always present while Core is enabled. */
    default ChatTags chatTags() {
        return service(ChatTags.class).orElse(ChatTags.NOOP);
    }

    /** Mailbox (implemented by Economy). If absent, the caller defers. */
    default Optional<MailService> mail() {
        return service(MailService.class);
    }

    /** Network parties (Core). If absent, everyone is solo. */
    default Optional<PartyService> parties() {
        return service(PartyService.class);
    }
}
