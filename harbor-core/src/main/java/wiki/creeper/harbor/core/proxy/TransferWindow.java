package wiki.creeper.harbor.core.proxy;

import io.papermc.paper.event.packet.ClientTickEndEvent;
import io.papermc.paper.event.player.PlayerClientLoadedWorldEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.task.Tasks;

/** Main-thread admission for automatic onward travel and live pack refreshes. */
public final class TransferWindow implements Listener {
    private final Tasks tasks;
    private final Logger log;
    private final Map<UUID, State> sessions = new HashMap<>();

    public TransferWindow(Tasks tasks, Logger log) {
        this.tasks = tasks;
        this.log = log;
    }

    static final class State {
        final int joined;
        private int lastTick;
        private int loadedAt;
        private boolean loaded;
        private boolean ticked;
        private boolean moving;
        private int moveAt;
        private @Nullable String preparing;
        private boolean aborted;
        private boolean refreshing;
        private int refreshAt;
        private boolean scheduled;

        State(int now) {
            joined = now;
            lastTick = now;
        }

        void loaded(int now, boolean timeout) {
            if (!timeout) {
                loaded = true;
                loadedAt = now;
            }
        }

        void tick(int now) {
            ticked = true;
            lastTick = now;
        }

        boolean responsive(int now) {
            return ticked
                    && now - lastTick <= 10
                    && (loaded ? now - loadedAt >= 10 : now - joined >= 200);
        }

        boolean canMove(int now) {
            return responsive(now) && !inFlight(now) && (!refreshing || now - refreshAt >= 1200);
        }

        boolean canRefresh(int now) {
            return now - joined >= 200
                    && canMove(now)
                    && !scheduled
                    && (!moving || now - moveAt >= 240);
        }

        void moving(int now) {
            moving = true;
            moveAt = now;
            preparing = null;
            aborted = false;
        }

        boolean inFlight(int now) {
            return moving && !aborted && now - moveAt < 60;
        }

        void preparing(String request) {
            if (moving) preparing = request;
        }

        void aborted(String request) {
            if (request.equals(preparing)) {
                // Allow a deliberate retry without shortening the resource pack grace period.
                aborted = true;
                preparing = null;
            }
        }

        void refresh(int now) {
            refreshing = true;
            refreshAt = now;
        }

        void finished() {
            refreshing = false;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        State state = new State(Bukkit.getCurrentTick());
        sessions.put(player.getUniqueId(), state);
        int previous = player.getSendViewDistance();
        if (previous > 4 || previous < 0) {
            player.setSendViewDistance(4);
            var _ = tasks.later(80, () -> restore(player, state, previous));
        }
    }

    private void restore(Player player, State state, int previous) {
        if (!current(player, state)) return;
        int now = Bukkit.getCurrentTick();
        if (!state.responsive(now) && now - state.joined < 400) {
            var _ = tasks.later(20, () -> restore(player, state, previous));
            return;
        }
        if (player.getSendViewDistance() == 4) player.setSendViewDistance(previous);
    }

    @EventHandler
    public void loaded(PlayerClientLoadedWorldEvent event) {
        var state = sessions.get(event.getPlayer().getUniqueId());
        if (state != null) state.loaded(Bukkit.getCurrentTick(), event.isTimeout());
    }

    @EventHandler
    public void tick(ClientTickEndEvent event) {
        var state = sessions.get(event.getPlayer().getUniqueId());
        if (state != null) state.tick(Bukkit.getCurrentTick());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    private boolean current(Player player, State state) {
        return player.isOnline() && sessions.get(player.getUniqueId()) == state;
    }

    void preparing(UUID player, String request) {
        var state = sessions.get(player);
        if (state != null) state.preparing(request);
    }

    void aborted(UUID player, String request) {
        var state = sessions.get(player);
        if (state != null) state.aborted(request);
    }

    public void travel(Player player, Runnable run) {
        State state = sessions.get(player.getUniqueId());
        if (state == null || state.scheduled || !current(player, state)) return;
        int now = Bukkit.getCurrentTick();
        if (state.inFlight(now)) return;
        state.scheduled = true;
        attempt(player, state, run, now);
    }

    private void attempt(Player player, State state, Runnable run, int start) {
        if (!current(player, state)) return;
        int now = Bukkit.getCurrentTick();
        if (state.canMove(now)) {
            state.scheduled = false;
            state.moving(now);
            log.info("Transfer ready after {} ticks, worldLoaded={}", now - start, state.loaded);
            run.run();
        } else if (now - start >= 1400) {
            state.scheduled = false;
            log.warn("Cancelled pending transfer without client ticks");
        } else {
            var _ = tasks.later(5, () -> attempt(player, state, run, start));
        }
    }

    public boolean beginRefresh(Player player) {
        State state = sessions.get(player.getUniqueId());
        int now = Bukkit.getCurrentTick();
        if (state == null || !current(player, state) || !state.canRefresh(now)) return false;
        state.refresh(now);
        return true;
    }

    public void finishRefresh(Player player) {
        State state = sessions.get(player.getUniqueId());
        if (state != null && current(player, state)) state.finished();
    }
}
