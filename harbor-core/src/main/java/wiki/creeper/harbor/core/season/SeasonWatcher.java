package wiki.creeper.harbor.core.season;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Watches season_meta while the server runs (proposed). {@link CurrentSeason} picks the season at
 * startup; the season is wired into players, currencies and module caches, so it is not swapped at
 * runtime (the transition design restarts every server after OPEN). Instead, once season_meta says
 * another season is ACTIVE, this server is stale:
 *
 * <ul>
 *   <li>new logins are refused (server operators excepted) so nobody plays and saves into the
 *       closed season, and the heartbeat reports "not accepting" so the proxy routes elsewhere
 *   <li>online holders of harbor.admin.reload and the console are told to restart
 *   <li>with balance.yml season_watch.restart_when_empty, an empty stale server shuts down (the
 *       host restarts it into the new season)
 * </ul>
 *
 * <p>Re-read on the Season module's harbor:season MetaChanged notice (sent at every state change,
 * including OPEN) and every season_watch.check_s seconds. Read failures keep the last result. Off
 * with season.source: config.
 */
public final class SeasonWatcher implements Listener {

    /**
     * Same simple name and fields as the Season module's MetaChanged (the bus matches record
     * names), so Core can listen without depending on Season.
     */
    public record MetaChanged(int season) {}

    private static final Channel<MetaChanged> META =
            new Channel<>("harbor:season", MetaChanged.class);

    private static final String ADMIN_PERMISSION = "harbor.admin.reload";

    private final InfraConfig infra;
    private final Database db;
    private final MessageBus bus;
    private final Tasks tasks;
    private final MessageService messages;
    private final Supplier<Balance> balance;
    private final Logger log;
    private volatile CurrentSeason.@Nullable Row stale;

    public SeasonWatcher(
            InfraConfig infra,
            Database db,
            MessageBus bus,
            Tasks tasks,
            MessageService messages,
            Supplier<Balance> balance,
            Logger log) {
        this.infra = infra;
        this.db = db;
        this.bus = bus;
        this.tasks = tasks;
        this.messages = messages;
        this.balance = balance;
        this.log = log;
    }

    public void start() {
        if (!infra.seasonFromDb()) {
            return;
        }
        bus.subscribe(META, envelope -> tasks.main().execute(this::check));
        long period = Math.max(10, balance.get().integer("season_watch.check_s", 60)) * 20L;
        var _ = tasks.timer(period, period, this::check);
    }

    /** Whether season_meta has moved on to another season (this server should restart). */
    public boolean stale() {
        return stale != null;
    }

    /** Main thread: re-reads season_meta on a virtual thread and applies the result. */
    public void check() {
        var _ =
                db.async(CurrentSeason::read)
                        .thenAcceptAsync(this::apply, tasks.main())
                        .exceptionally(
                                e -> {
                                    log.warn(
                                            "season_meta 확인 실패: {}",
                                            String.valueOf(e.getMessage()));
                                    return null;
                                });
    }

    private void apply(Optional<CurrentSeason.Row> found) {
        int running = infra.season().value();
        CurrentSeason.Row before = stale;
        // Only an ACTIVE row for another season counts: TRANSITIONING of the running season is the
        // normal state during a transition
        Optional<CurrentSeason.Row> moved =
                found.filter(r -> r.season() != running && "ACTIVE".equals(r.state()));
        if (moved.isEmpty()) {
            if (before != null) {
                log.info("season_meta가 다시 시즌 {}을(를) 가리킵니다. 접속 제한을 풉니다", running);
            }
            stale = null;
            return;
        }
        CurrentSeason.Row row = moved.get();
        stale = row;
        if (before == null) {
            log.warn(
                    "season_meta의 ACTIVE 시즌이 {}입니다 (이 서버는 시즌 {}). 새 접속을 막습니다. 서버를 다시 켜야 새 시즌으로 돕니다",
                    row.season(),
                    running);
            Component notice =
                    messages.get(
                            "server.season_restart_notice",
                            Placeholder.unparsed("season", String.valueOf(row.season())),
                            Placeholder.unparsed("running", String.valueOf(running)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission(ADMIN_PERMISSION)) {
                    p.sendMessage(notice);
                }
            }
        }
        if (Bukkit.getOnlinePlayers().isEmpty()
                && balance.get().bool("season_watch.restart_when_empty", false)) {
            log.warn("시즌 {}로 넘어가 빈 서버를 종료합니다 (season_watch.restart_when_empty)", row.season());
            Bukkit.shutdown();
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        CurrentSeason.Row row = stale;
        if (row == null || event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        UUID uuid = event.getUniqueId();
        for (OfflinePlayer op : Bukkit.getOperators()) {
            if (op.getUniqueId().equals(uuid)) {
                return;
            }
        }
        event.disallow(
                AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                messages.get(
                        "server.season_restart_required",
                        Placeholder.unparsed("season", String.valueOf(row.season()))));
    }
}
