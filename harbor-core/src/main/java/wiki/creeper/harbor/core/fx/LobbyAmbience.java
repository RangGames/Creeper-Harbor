package wiki.creeper.harbor.core.fx;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.AmbienceDef;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.AmbienceFx;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Shader look of the lobby (lobby server only, proposed): the lobby has no World module and no
 * regions, so players with shader effects on would see the vanilla look there. Every 10 ticks this
 * hands the world/ambience.yml entry named by balance.yml {@code lobby.ambience} (a region ID,
 * blank for none) to {@link AmbienceFx} for every player, with its time-of-day phases. Only the
 * shader look: lobby music is {@code LobbyMusic}, and the entry's particles, weather and sounds are
 * not played. Players with shader effects off (or every look option off in /설정) get nothing. Main
 * thread only.
 */
public final class LobbyAmbience implements Listener {

    private static final long PERIOD = 10;

    private final Supplier<ContentSnapshot> content;
    private final AmbienceFx fx;

    public LobbyAmbience(Supplier<ContentSnapshot> content, Tasks tasks, FxService service) {
        this.content = content;
        this.fx = new AmbienceFx(tasks, service);
    }

    public void start(Tasks tasks) {
        var _ = tasks.timer(PERIOD, PERIOD, this::tick);
        fx.start();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        fx.quit(event.getPlayer().getUniqueId());
    }

    private void tick() {
        Optional<AmbienceDef> def = look();
        long worldTime = overworldTime();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (def.isEmpty()) {
                fx.leave(player);
                continue;
            }
            // A player shown a fixed time of their own gets that time's look (as in World)
            long time =
                    player.isPlayerTimeRelative()
                            ? worldTime
                            : Math.floorMod(player.getPlayerTime(), 24000L);
            var _ = fx.update(player, def.get(), time);
        }
    }

    private Optional<AmbienceDef> look() {
        ContentSnapshot snapshot = content.get();
        String raw = snapshot.single(Balance.TYPE).string("lobby.ambience").orElse("").trim();
        if (raw.isEmpty() || !raw.startsWith(RegionId.PREFIX)) {
            return Optional.empty();
        }
        try {
            return snapshot.get(AmbienceDef.TYPE, HarborId.parse(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static long overworldTime() {
        List<World> worlds = Bukkit.getWorlds();
        return worlds.isEmpty() ? 6000 : worlds.getFirst().getTime();
    }
}
