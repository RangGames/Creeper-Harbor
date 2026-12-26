package wiki.creeper.harbor.boss.party;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/** A single outstanding, expiring ready check per player across both instanced activities. */
public final class PartyReady implements Listener {
    private static final int SECONDS = 30;
    private final Map<UUID, ReadyCheck> checks = new HashMap<>();
    private final Tasks tasks;
    private final HarborApi api;

    public PartyReady(HarborApi api, Tasks tasks) {
        this.api = api;
        this.tasks = tasks;
    }

    public boolean pending(UUID id) {
        return checks.containsKey(id);
    }

    /** No slot, counter or return point is allocated until everyone has opted in. */
    public boolean ask(List<UUID> members, String name, boolean dungeon, Runnable approved) {
        if (members.stream().anyMatch(this::pending)) return false;
        ReadyCheck check =
                new ReadyCheck(members, System.nanoTime() + TimeUnit.SECONDS.toNanos(SECONDS));
        check.members().forEach(id -> checks.put(id, check));
        // NPC dialogs close at the end of the click handler. Display ours on the next tick.
        var _ = tasks.later(1, () -> show(check, name, dungeon, approved));
        var _ = tasks.later(20L * SECONDS, () -> cancel(check, "embark.expired"));
        return true;
    }

    private void show(ReadyCheck check, String name, boolean dungeon, Runnable approved) {
        for (UUID id : check.members()) {
            if (checks.get(id) != check) return;
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline() || api.players().frozen(id)) {
                cancel(check, "embark.cancelled");
                return;
            }
            var msg = api.messages();
            api.dialogs()
                    .confirm(
                            p,
                            msg.get("embark.title"),
                            List.of(
                                    msg.get(
                                            dungeon ? "embark.dungeon" : "embark.raid",
                                            Placeholder.parsed("name", name)),
                                    msg.get(
                                            "embark.timeout",
                                            Placeholder.unparsed(
                                                    "seconds", Integer.toString(SECONDS)))),
                            msg.get("embark.yes"),
                            msg.get("embark.no"),
                            yes -> {
                                if (checks.get(id) != check || !p.isOnline()) return;
                                switch (check.answer(id, yes, System.nanoTime())) {
                                    case DECLINED -> cancel(check, "embark.declined");
                                    case EXPIRED -> cancel(check, "embark.expired");
                                    case WAITING -> {
                                        for (UUID member : check.members()) {
                                            Player peer = Bukkit.getPlayer(member);
                                            if (peer != null)
                                                msg.send(
                                                        peer,
                                                        "embark.progress",
                                                        Placeholder.unparsed(
                                                                "count",
                                                                Integer.toString(check.count())),
                                                        Placeholder.unparsed(
                                                                "total",
                                                                Integer.toString(
                                                                        check.members().size())));
                                        }
                                    }
                                    case APPROVED -> {
                                        remove(check);
                                        approved.run();
                                    }
                                    case IGNORED -> {}
                                }
                            });
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        ReadyCheck check = checks.get(event.getPlayer().getUniqueId());
        if (check != null) cancel(check, "embark.cancelled");
    }

    private void cancel(ReadyCheck check, String key) {
        if (checks.get(check.members().getFirst()) != check) return;
        remove(check);
        for (UUID id : check.members()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) api.messages().send(p, key);
        }
    }

    private void remove(ReadyCheck check) {
        check.members().forEach(id -> checks.remove(id, check));
    }
}
