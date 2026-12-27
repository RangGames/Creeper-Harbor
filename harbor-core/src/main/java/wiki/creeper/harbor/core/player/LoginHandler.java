package wiki.creeper.harbor.core.player;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.session.ClaimResult;
import wiki.creeper.harbor.common.session.SessionAudit;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.core.api.MessageService;

record LoginHandler(
        String server,
        Database db,
        SessionLocks locks,
        MessageService messages,
        Logger log,
        QuitTracker quits,
        PendingLogins<PlayerState> pending,
        PlayerLoader loader) {
    void load(AsyncPlayerPreLoginEvent event, UUID uuid) {
        if (!pending.reserve(uuid)) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("session.busy"));
            return;
        }
        boolean loaded = false;
        try {
            loaded = claimAndLoad(event, uuid);
        } finally {
            if (!loaded) {
                pending.cancel(uuid);
            }
        }
        if (loaded) {
            Instant until = Instant.now().plus(SessionLocks.TTL);
            var _ = db.asyncVoid(c -> SessionAudit.recordOwner(c, uuid, server, until));
        }
    }

    private Component busy(UUID uuid) {
        long seconds = locks.handoffSecondsLeft(uuid);
        if (seconds > 0 && messages.has("session.handoff_timed")) {
            return messages.get(
                    "session.handoff_timed",
                    Placeholder.unparsed("seconds", Long.toString(seconds)));
        }
        return messages.get("session.busy");
    }

    private boolean claimAndLoad(AsyncPlayerPreLoginEvent event, UUID uuid) {
        // Rejoining the same server: reading before the previous connection's quit save finishes
        // loads unsaved data (everything since the last autosave rolls back and gets duplicated),
        // and the previous connection's lock release removes the new connection's lock (the lock
        // value is the same, "owned:this server")
        if (!quits.awaitPreviousSession(uuid)) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("session.busy"));
            return false;
        }
        ClaimResult claim = locks.awaitClaim(uuid, server, SessionLocks.HANDOFF_WAIT);
        if (!claim.isClaimed()) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    claim == ClaimResult.BUSY ? busy(uuid) : messages.get("session.unavailable"));
            return false;
        }
        pending.claimed(uuid);
        try {
            PlayerState state = loader.load(uuid, event.getName());
            var connection = event.getConnection();
            pending.loaded(uuid, state, connection::isConnected, System.nanoTime());
        } catch (SQLException | ExecutionException | TimeoutException | RuntimeException e) {
            log.error("플레이어 데이터 로드 실패: {} ({})", event.getName(), uuid, e);
            locks.release(uuid, server);
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("player.load_failed"));
            return false;
        } catch (InterruptedException e) {
            locks.release(uuid, server);
            Thread.currentThread().interrupt();
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("player.load_failed"));
            return false;
        }
        return true;
    }
}
