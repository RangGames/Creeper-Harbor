package wiki.creeper.harbor.core.pack;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.common.pack.PublishedPack;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.proxy.TransferWindow;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Live pack updates across all servers (proposed). The lobby's {@link ResourcePacks} sends the
 * packs on join; when the auto-built pack changes later, players already on a main server would
 * keep the old pack until they pass through the lobby again. This resends only the auto-built pack
 * under the same pack ID, so the client swaps that one pack and keeps the others. Sent as not
 * required: declining mid-game must not disconnect anyone (the lobby still enforces it on the next
 * join).
 */
public final class PackRefresh implements Listener {

    /** Same ID as {@link ResourcePacks} uses for the auto-built pack. */
    static final UUID AUTO_PACK_ID =
            UUID.nameUUIDFromBytes("harbor-pack:auto".getBytes(StandardCharsets.UTF_8));

    private final MessageService messages;

    private final PackManager packs;
    private final Tasks tasks;
    private final TransferWindow window;
    private final Redis redis;
    private int version;

    public PackRefresh(
            PackManager packs,
            MessageService messages,
            Tasks tasks,
            TransferWindow window,
            Redis redis) {
        this.messages = messages;
        this.packs = packs;
        this.tasks = tasks;
        this.window = window;
        this.redis = redis;
        packs.onChange(
                pack -> {
                    int generation = ++version;
                    var _ =
                            tasks.later(
                                    200,
                                    () -> {
                                        if (generation != version) return;
                                        for (Player player : Bukkit.getOnlinePlayers())
                                            check(player, pack, generation, 0);
                                    });
                });
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        int generation = version;
        var _ =
                tasks.later(
                        240,
                        () -> {
                            if (generation == version && player.isOnline())
                                packs.current()
                                        .ifPresent(pack -> check(player, pack, generation, 0));
                        });
    }

    private void check(Player player, PublishedPack pack, int generation, int retries) {
        if (!player.isOnline() || generation != version) return;
        var info =
                ResourcePackInfo.resourcePackInfo(
                        AUTO_PACK_ID, URI.create(pack.url()), pack.sha1());
        String key = ProxyMessages.PACK_APPLIED_PREFIX + player.getUniqueId();
        String signature = ResourcePacks.signature(List.of(info));
        var _ =
                tasks.supplyAsync(() -> redis.sync().get(key))
                        .thenAcceptAsync(
                                applied -> {
                                    if (!player.isOnline()
                                            || generation != version
                                            || applied == null
                                            || !needsUpdate(applied, signature)) return;
                                    if (window.beginRefresh(player)) {
                                        send(player, info, key, applied, signature, generation);
                                    } else if (retries < 12) {
                                        var _ =
                                                tasks.later(
                                                        100,
                                                        () ->
                                                                check(
                                                                        player,
                                                                        pack,
                                                                        generation,
                                                                        retries + 1));
                                    }
                                },
                                tasks.main())
                        .exceptionally(error -> null);
    }

    private void send(
            Player player,
            ResourcePackInfo info,
            String key,
            String previous,
            String signature,
            int generation) {
        player.sendResourcePacks(
                ResourcePackRequest.resourcePackRequest()
                        .packs(info)
                        .required(false)
                        .replace(false)
                        .prompt(messages.get("resourcepack.updated"))
                        .callback(
                                (id, status, audience) -> {
                                    if (status.intermediate()) return;
                                    tasks.main()
                                            .execute(
                                                    () -> {
                                                        if (!player.isOnline()) return;
                                                        window.finishRefresh(player);
                                                        if (status
                                                                        == ResourcePackStatus
                                                                                .SUCCESSFULLY_LOADED
                                                                && generation == version)
                                                            remember(key, previous, signature);
                                                    });
                                })
                        .build());
    }

    // Do not recreate a disconnected session or overwrite a newer successful load.
    private void remember(String key, String previous, String signature) {
        String compareAndSet =
                "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('set',KEYS[1],ARGV[2],'KEEPTTL') end return nil";
        var _ =
                tasks.async(
                        () ->
                                redis.sync()
                                        .eval(
                                                compareAndSet,
                                                io.lettuce.core.ScriptOutputType.STATUS,
                                                new String[] {key},
                                                previous,
                                                signature));
    }

    static boolean needsUpdate(
            @org.jspecify.annotations.Nullable String applied, String signature) {
        return applied != null
                && applied.startsWith(AUTO_PACK_ID + "=")
                && !applied.contains(",")
                && !applied.equals(signature);
    }
}
