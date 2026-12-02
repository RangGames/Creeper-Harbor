package wiki.creeper.harbor.npc.editor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.id.NpcId;

/**
 * The NPC each admin has selected for /harbor npc placement commands (Citizens-style selection,
 * proposed). Memory only, main thread only. Cleared on quit.
 */
public final class NpcSelection implements Listener {

    /** Permission for placement editing (also enables Shift + left-click selection). */
    public static final String PERMISSION = "harbor.admin.npc.edit";

    private static final String CONSOLE = "console";

    private final Map<String, NpcId> selected = new HashMap<>();

    public void select(CommandSender sender, NpcId id) {
        selected.put(key(sender), id);
    }

    public Optional<NpcId> get(CommandSender sender) {
        return Optional.ofNullable(selected.get(key(sender)));
    }

    /** Drops every selection of a removed NPC. */
    public void forget(NpcId id) {
        selected.values().removeIf(id::equals);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        selected.remove(key(event.getPlayer()));
    }

    private static String key(CommandSender sender) {
        return sender instanceof Player p ? p.getUniqueId().toString() : CONSOLE;
    }
}
