package wiki.creeper.harbor.core.pack;

import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.proxy.ProxyMessages.PackStatus;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Resource pack delivery ('16. Plugin design' 5.11). Runs on the lobby server only: on join it
 * sends the base pack + season pack as required packs and reports the result to the proxy as
 * PackStatus (only LOADED enters the queue). On decline or failure the player stays in the lobby
 * and a Dialog explains how to install. A changed pack has a new SHA-1, so it is downloaded again
 * on the next join.
 *
 * <p>The packs are sent during the configuration phase ({@link
 * AsyncPlayerConnectionConfigureEvent}, before the player enters the world), and the connection
 * waits there until every pack reaches a final status. The client shows only its own
 * download/loading screen, so models and fonts are never seen without the pack. A decline or
 * failure still lets the player into the lobby, and the Dialog is shown after join. Play-phase
 * sending remains for pack changes while online and as a fallback when the configuration phase did
 * not handle the player.
 *
 * <p>When returning from a main server to the lobby within the same connection (/lobby, AFK, NPC),
 * the client still has the packs, so they are not resent: the signature of the applied pack set is
 * stored in Redis {@code harbor:pack_applied:<uuid>}, and if it matches on join, LOADED is reported
 * immediately. The proxy deletes it on disconnect (proposed).
 *
 * <p>Packs sent = harbor-infra.yml resource_packs + the auto-built pack ({@link PackManager}, if
 * any). Live changes use the same delayed updater as the other servers.
 */
public final class ResourcePacks implements Listener {

    private final List<ResourcePackInfo> configured;
    private final PackManager packManager;
    private final MessageBus bus;
    private final MessageService messages;
    private final Dialogs dialogs;
    private final Redis redis;
    private final Tasks tasks;
    private final Map<UUID, Set<UUID>> loaded = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> requested = new ConcurrentHashMap<>();

    /** Configuration-phase result per player, consumed on join (true = loaded). */
    private final Map<UUID, Boolean> configResult = new ConcurrentHashMap<>();

    /**
     * Longest wait for the configuration-phase download (proposed value). PlayerManager keeps the
     * pre-login data longer than this.
     */
    public static final long CONFIGURE_TIMEOUT_SECONDS = 180;

    public ResourcePacks(
            InfraConfig infra,
            PackManager packManager,
            MessageBus bus,
            MessageService messages,
            Dialogs dialogs,
            Redis redis,
            Tasks tasks) {
        this.packManager = packManager;
        this.configured =
                infra.resourcePacks().stream()
                        .map(
                                p ->
                                        ResourcePackInfo.resourcePackInfo(
                                                UUID.nameUUIDFromBytes(
                                                        ("harbor-pack:" + p.id())
                                                                .getBytes(StandardCharsets.UTF_8)),
                                                URI.create(p.url()),
                                                p.sha1()))
                        .toList();
        this.bus = bus;
        this.messages = messages;
        this.dialogs = dialogs;
        this.redis = redis;
        this.tasks = tasks;
    }

    /** Packs to send now. */
    private List<ResourcePackInfo> packs() {
        List<ResourcePackInfo> all = new ArrayList<>(configured);
        packManager
                .current()
                .ifPresent(
                        p ->
                                all.add(
                                        ResourcePackInfo.resourcePackInfo(
                                                PackRefresh.AUTO_PACK_ID,
                                                URI.create(p.url()),
                                                p.sha1())));
        return all;
    }

    /**
     * Sends the packs before the player enters the world and blocks this (async) configuration
     * thread until every pack reaches a final status, the client disconnects, or the timeout.
     */
    @EventHandler
    public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
        PlayerConfigurationConnection connection = event.getConnection();
        if (!connection.isConnected()) return;
        UUID uuid = connection.getProfile().getId();
        if (uuid == null) {
            return;
        }
        List<ResourcePackInfo> packs = packs();
        if (packs.isEmpty()) {
            configResult.put(uuid, true);
            return;
        }
        String signature = signature(packs);
        String applied;
        try {
            applied = redis.sync().get(ProxyMessages.PACK_APPLIED_PREFIX + uuid);
        } catch (RuntimeException e) {
            applied = null;
        }
        if (signature.equals(applied)) {
            configResult.put(uuid, true);
            return;
        }
        Set<UUID> pending = ConcurrentHashMap.newKeySet();
        packs.forEach(p -> pending.add(p.id()));
        CompletableFuture<PackStatus.Status> result = new CompletableFuture<>();
        connection
                .getAudience()
                .sendResourcePacks(
                        ResourcePackRequest.resourcePackRequest()
                                .packs(packs)
                                .required(true)
                                .replace(false)
                                .prompt(messages.get("resourcepack.prompt"))
                                .callback(
                                        (id, status, audience) -> {
                                            if (status.intermediate()) {
                                                return;
                                            }
                                            if (status != ResourcePackStatus.SUCCESSFULLY_LOADED) {
                                                result.complete(
                                                        status == ResourcePackStatus.DECLINED
                                                                ? PackStatus.Status.DECLINED
                                                                : PackStatus.Status.FAILED);
                                                return;
                                            }
                                            pending.remove(id);
                                            if (pending.isEmpty()) {
                                                result.complete(PackStatus.Status.LOADED);
                                            }
                                        })
                                .build());
        PackStatus.Status status = await(connection, result);
        if (status == null) {
            return; // disconnected while waiting
        }
        if (status == PackStatus.Status.LOADED) {
            remember(uuid, signature);
        } else {
            report(uuid, status);
        }
        configResult.put(uuid, status == PackStatus.Status.LOADED);
    }

    /** Waits for the result; null when the client disconnected. A timeout counts as failure. */
    private static PackStatus.@Nullable Status await(
            PlayerConfigurationConnection connection, CompletableFuture<PackStatus.Status> result) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CONFIGURE_TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            if (!connection.isConnected()) {
                return null;
            }
            try {
                return result.get(1, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                // poll the connection again
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return PackStatus.Status.FAILED;
            } catch (java.util.concurrent.ExecutionException e) {
                return PackStatus.Status.FAILED;
            }
        }
        return connection.isConnected() ? PackStatus.Status.FAILED : null;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Boolean preloaded = configResult.remove(player.getUniqueId());
        if (preloaded != null) {
            if (!preloaded) {
                showFailure(player);
            } else {
                // Queue admission (including raid rejoin) can trigger a proxy handoff immediately.
                // Wait for the lobby session and this exact connection to finish joining first.
                var _ =
                        tasks.sync(
                                () -> {
                                    if (player.isOnline()) report(player, PackStatus.Status.LOADED);
                                });
            }
            return;
        }
        List<ResourcePackInfo> packs = packs();
        if (packs.isEmpty()) {
            send(player);
            return;
        }
        String signature = signature(packs);
        String key = ProxyMessages.PACK_APPLIED_PREFIX + player.getUniqueId();
        var _ =
                tasks.supplyAsync(() -> redis.sync().get(key))
                        .exceptionally(e -> null)
                        .thenAcceptAsync(
                                applied -> {
                                    if (!player.isOnline()) {
                                        return;
                                    }
                                    if (signature.equals(applied)) {
                                        report(player, PackStatus.Status.LOADED);
                                    } else {
                                        send(player);
                                    }
                                },
                                tasks.main());
    }

    /** Pack set signature (ID and SHA-1, sorted). */
    static String signature(List<ResourcePackInfo> packs) {
        List<String> parts = new ArrayList<>();
        for (ResourcePackInfo p : packs) {
            parts.add(p.id() + "=" + p.hash());
        }
        parts.sort(null);
        return String.join(",", parts);
    }

    private void remember(Player player) {
        remember(player.getUniqueId(), signature(packs()));
    }

    private void remember(UUID uuid, String signature) {
        String key = ProxyMessages.PACK_APPLIED_PREFIX + uuid;
        var _ =
                tasks.async(
                        () ->
                                redis.sync()
                                        .set(
                                                key,
                                                signature,
                                                io.lettuce.core.SetArgs.Builder.ex(
                                                        ProxyMessages.PACK_APPLIED_TTL_SECONDS)));
    }

    private void send(Player player) {
        List<ResourcePackInfo> packs = packs();
        if (packs.isEmpty()) {
            report(player, PackStatus.Status.LOADED);
            return;
        }
        Set<UUID> ids = new HashSet<>();
        packs.forEach(p -> ids.add(p.id()));
        requested.put(player.getUniqueId(), ids);
        loaded.put(player.getUniqueId(), ConcurrentHashMap.newKeySet());
        player.sendResourcePacks(
                ResourcePackRequest.resourcePackRequest()
                        .packs(packs)
                        .required(true)
                        .replace(false)
                        .prompt(messages.get("resourcepack.prompt"))
                        .build());
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        Player player = event.getPlayer();
        if (!requested.containsKey(player.getUniqueId())) {
            return; // not a play-phase request (configuration-phase packs use the callback)
        }
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                Set<UUID> done =
                        loaded.computeIfAbsent(
                                player.getUniqueId(), k -> ConcurrentHashMap.newKeySet());
                done.add(event.getID());
                if (done.containsAll(requested.getOrDefault(player.getUniqueId(), Set.of()))) {
                    report(player, PackStatus.Status.LOADED);
                    remember(player);
                }
            }
            case DECLINED -> fail(player, PackStatus.Status.DECLINED);
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED ->
                    fail(player, PackStatus.Status.FAILED);
            default -> {
                // ACCEPTED, DOWNLOADED: in progress
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        loaded.remove(event.getPlayer().getUniqueId());
        requested.remove(event.getPlayer().getUniqueId());
        configResult.remove(event.getPlayer().getUniqueId());
    }

    private void fail(Player player, PackStatus.Status status) {
        report(player, status);
        showFailure(player);
    }

    private void showFailure(Player player) {
        dialogs.notice(
                player,
                messages.get("resourcepack.failed.title"),
                List.of(messages.get("resourcepack.failed.body")));
    }

    private void report(Player player, PackStatus.Status status) {
        report(player.getUniqueId(), status);
    }

    private void report(UUID uuid, PackStatus.Status status) {
        bus.publish(ProxyMessages.toProxy(PackStatus.class), new PackStatus(uuid, status));
    }
}
