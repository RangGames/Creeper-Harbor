package wiki.creeper.harbor.core.pack;

import java.util.HashMap;
import java.util.Map;
import net.kyori.adventure.sound.SoundStop;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.content.type.SoundTable;
import wiki.creeper.harbor.common.redis.Channels;
import wiki.creeper.harbor.common.redis.MessageBus;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.core.api.event.CurrencyChangedEvent;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Common sounds played by Core regardless of module ('15. Sound' 4.5, 4.7, proposed).
 *
 * <ul>
 *   <li>Currency change: sounds.yml currency table (gold sell/buy = ui.coin, mulbineul gain =
 *       ui.mulbineul). After commit, on the main thread, to that player only
 *   <li>Server announcements (harbor:announce: legendary catch, new record, boss): event.announce
 *       to everyone on this server. The announcement text is sent by the proxy
 * </ul>
 */
public final class SoundCues implements Listener {

    public static final String ANNOUNCE = "harbor:event.announce";

    private final ContentService content;

    private final FlagService flags;
    private final Map<String, Long> recent = new HashMap<>();

    public SoundCues(ContentService content, FlagService flags) {
        this.content = content;
        this.flags = flags;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void join(PlayerJoinEvent event) {
        var id = event.getPlayer().getUniqueId();
        SoundPreferences.update(
                id,
                SoundPreferences.read(flags.playerValue(id, SoundPreferences.FLAG).orElse(null)));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        SoundPreferences.update(event.getPlayer().getUniqueId(), SoundPreferences.DEFAULT);
    }

    @EventHandler
    public void changed(PlayerFlagChangedEvent event) {
        if (!SoundPreferences.FLAG.equals(event.flag())) return;
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) return;
        var before = SoundPreferences.current(event.player());
        var next = SoundPreferences.read(event.value());
        SoundPreferences.update(event.player(), next);
        if (!next.selected(SoundPreferences.ALL)) {
            player.stopSound(SoundStop.all());
            return;
        }
        if (before.selected(SoundPreferences.SHIP) && !next.selected(SoundPreferences.SHIP)) {
            for (String name :
                    java.util.List.of(
                            "engine_loop", "icebreaker_loop", "bell", "repair", "hull_hit"))
                player.stopSound(
                        SoundStop.named(net.kyori.adventure.key.Key.key("harbor:ship." + name)));
        }
        if (before.selected(SoundPreferences.RECORD) && !next.selected(SoundPreferences.RECORD))
            player.stopSound(
                    SoundStop.named(net.kyori.adventure.key.Key.key("harbor:catch.new_record")));
    }

    public void subscribe(MessageBus bus, Tasks tasks) {
        bus.subscribe(
                Channels.ANNOUNCEMENTS,
                envelope -> tasks.main().execute(() -> announce(envelope.payload())));
    }

    // The same catch may produce both a server record and a Hall of Fame message.
    boolean shouldPlay(Channels.Announcement announcement, long now) {
        String id = announcement.fishingRecord();
        if (id == null) return true;
        recent.values().removeIf(time -> now - time > 30000L);
        return recent.putIfAbsent(id, now) == null;
    }

    static float volume(Channels.Announcement announcement) {
        return announcement.firstPlace() ? 1f / 3f : 1f;
    }

    static int group(Channels.Announcement announcement) {
        if (announcement.npcArrival()) return SoundPreferences.NPC;
        return announcement.fishingRecord() == null
                ? SoundPreferences.ALL
                : SoundPreferences.RECORD;
    }

    private void announce(Channels.Announcement announcement) {
        if (!shouldPlay(announcement, System.currentTimeMillis())) return;
        int group = group(announcement);
        HarborSounds.play(
                Bukkit.getOnlinePlayers().stream()
                        .filter(p -> SoundPreferences.current(p.getUniqueId()).audible(group))
                        .toList(),
                ANNOUNCE,
                HarborSounds.Options.DEFAULT.withVolume(volume(announcement)));
    }

    @EventHandler
    public void onCurrency(CurrencyChangedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) {
            return;
        }
        SoundTable table = content.snapshot().single(SoundTable.TYPE);
        table.cue(event.currency())
                .filter(cue -> cue.matches(event.reason(), event.delta()))
                .ifPresent(cue -> HarborSounds.play(player, cue.sound()));
    }
}
