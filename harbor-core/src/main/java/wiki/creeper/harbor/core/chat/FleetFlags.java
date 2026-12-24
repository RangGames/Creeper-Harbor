package wiki.creeper.harbor.core.chat;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.core.api.FleetPixels;
import wiki.creeper.harbor.core.task.Tasks;

/** Read-only chat projection, including servers without the Social plugin. */
public final class FleetFlags implements Listener {
    private final Database database;
    private final Tasks tasks;
    private final Logger log;
    private final Map<UUID, Component> flags = new HashMap<>();
    private final Map<UUID, Long> pending = new HashMap<>();
    private long sequence;
    private boolean scheduled;

    public FleetFlags(Database database, Tasks tasks, MessageBus bus, Logger log) {
        this.database = database;
        this.tasks = tasks;
        this.log = log;
        bus.subscribe(FleetPixels.CHANGES, event -> tasks.main().execute(this::request));
        var _ = tasks.timer(20, 1200, this::request);
    }

    public Component flag(Player player) {
        return flags.getOrDefault(player.getUniqueId(), Component.empty());
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        load(List.of(event.getPlayer().getUniqueId()));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        flags.remove(id);
        pending.remove(id);
    }

    private void request() {
        if (scheduled) return;
        scheduled = true;
        var _ =
                tasks.later(
                        2,
                        () -> {
                            scheduled = false;
                            load(
                                    Bukkit.getOnlinePlayers().stream()
                                            .map(Player::getUniqueId)
                                            .toList());
                        });
    }

    private void load(List<UUID> ids) {
        if (ids.isEmpty()) return;
        long revision = ++sequence;
        ids.forEach(id -> pending.put(id, revision));
        var _ =
                database.async(
                                c -> {
                                    Map<UUID, Component> result = new HashMap<>();
                                    Map<String, Component> distinct = new HashMap<>();
                                    String params =
                                            String.join(",", Collections.nCopies(ids.size(), "?"));
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT m.uuid,f.badge FROM social_crew m JOIN social_fleet f ON f.id=m.fleet WHERE NOT f.closed AND m.uuid IN ("
                                                            + params
                                                            + ")")) {
                                        int i = 0;
                                        for (UUID id : ids) ps.setObject(++i, id);
                                        try (var rows = ps.executeQuery()) {
                                            while (rows.next())
                                                result.put(
                                                        rows.getObject(1, UUID.class),
                                                        distinct.computeIfAbsent(
                                                                rows.getString(2),
                                                                FleetPixels::render));
                                        }
                                    } catch (java.sql.SQLException ex) {
                                        if (ex.getErrorCode() != 1146) throw ex;
                                    }
                                    return result;
                                })
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null)
                                        log.warn("Could not refresh fleet flags", error);
                                    for (UUID id : ids) {
                                        if (!pending.remove(id, revision) || error != null)
                                            continue;
                                        if (result.containsKey(id)) flags.put(id, result.get(id));
                                        else flags.remove(id);
                                    }
                                },
                                tasks.main());
    }
}
