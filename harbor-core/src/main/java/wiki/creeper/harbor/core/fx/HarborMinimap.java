package wiki.creeper.harbor.core.fx;

import com.mojang.brigadier.Command;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.task.Tasks;

/** North-up coastal chart. Size and visibility are persistent, guidance lasts one session. */
public final class HarborMinimap implements Listener {
    private static final String FLAG = "fx/settings/minimap";
    private static final String WORLD = "harbor_main";
    private final Map<UUID, Integer> destinations = new HashMap<>();
    private final FxManager fx;
    private final MessageService messages;
    private final FlagService flags;

    private HarborMinimap(FxManager fx, MessageService messages, FlagService flags) {
        this.fx = fx;
        this.messages = messages;
        this.flags = flags;
    }

    public static void start(
            JavaPlugin plugin,
            Tasks tasks,
            FxManager fx,
            MessageService messages,
            FlagService flags) {
        HarborMinimap map = new HarborMinimap(fx, messages, flags);
        Bukkit.getPluginManager().registerEvents(map, plugin);
        plugin.getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS, event -> map.register(event.registrar()));
        // Positions and heading already come from the shared camera bus every frame.
        tasks.timer(1, 5, () -> Bukkit.getOnlinePlayers().forEach(map::update));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        destinations.remove(event.getPlayer().getUniqueId());
    }

    static boolean covered(String world, double x, double z) {
        // The atlas includes a further 144 blocks of terrain around region/harbor.
        return WORLD.equals(world) && Math.abs(x) <= 512 && Math.abs(z) <= 512;
    }

    private static boolean inside(Player p) {
        return covered(p.getWorld().getName(), p.getX(), p.getZ());
    }

    private int size(UUID id) {
        return switch (flags.playerValue(id, FLAG).orElse("2")) {
            case "-1" -> -1;
            case "-2" -> -2;
            case "-3" -> -3;
            case "1" -> 1;
            case "3" -> 3;
            default -> 2;
        };
    }

    static int bits(int size, int guide) {
        if (size <= 0) return 0;
        int scale = size == 1 ? FxShared.W_MAP_SMALL : size == 3 ? FxShared.W_MAP_LARGE : 0;
        return FxShared.W_MAP | scale | guide;
    }

    private void update(Player player) {
        UUID id = player.getUniqueId();
        int value = 0;
        if (inside(player)
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isDead()
                && fx.enabled(player, FxOption.HUD)) {
            value = bits(size(id), destinations.getOrDefault(id, 0));
        }
        fx.minimap(player, value);
    }

    private void register(Commands commands) {
        var root = Commands.literal("미니맵").requires(source -> source.getSender() instanceof Player);
        root.executes(
                ctx -> {
                    messages.send(ctx.getSource().getSender(), "minimap.help");
                    return Command.SINGLE_SUCCESS;
                });
        for (String action : new String[] {"켜기", "끄기", "작게", "기본", "크게", "낚시용품점", "조선공", "안내종료"}) {
            root.then(
                    Commands.literal(action)
                            .executes(
                                    ctx -> {
                                        if (ctx.getSource().getSender() instanceof Player player)
                                            run(player, action);
                                        return Command.SINGLE_SUCCESS;
                                    }));
        }
        commands.register(root.build());
    }

    private void run(Player p, String action) {
        UUID id = p.getUniqueId();
        int old = size(id);
        int next = Math.abs(old);
        String key;
        switch (action) {
            case "끄기" -> {
                next = -next;
                destinations.remove(id);
                key = "off";
            }
            case "안내종료" -> {
                destinations.remove(id);
                next = old;
                key = "clear";
            }
            case "낚시용품점", "조선공" -> {
                if (!inside(p)) {
                    messages.send(p, "minimap.outside");
                    return;
                }
                boolean shop = action.equals("낚시용품점");
                destinations.put(id, shop ? FxShared.W_MAP_TACKLE : FxShared.W_MAP_SHIPYARD);
                key = shop ? "tackle" : "shipyard";
            }
            case "작게" -> {
                next = 1;
                key = "small";
            }
            case "기본" -> {
                next = 2;
                key = "normal";
            }
            case "크게" -> {
                next = 3;
                key = "large";
            }
            default -> key = "on";
        }
        if (old != next) {
            var _ =
                    flags.setPlayer(id, FlagService.Scope.PERM, FLAG, Integer.toString(next))
                            .handle(
                                    (ignored, error) -> {
                                        if (error != null && p.isOnline())
                                            messages.send(p, "fx_settings.save_failed");
                                        return null;
                                    });
        }
        update(p);
        messages.send(p, "minimap." + key);
        if (next > 0 && !fx.enabled(p, FxOption.HUD)) messages.send(p, "minimap.disabled");
    }
}
