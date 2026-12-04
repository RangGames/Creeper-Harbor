package wiki.creeper.harbor.collection.aquarium;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.content.Box;
import wiki.creeper.harbor.collection.service.Locs;
import wiki.creeper.harbor.common.content.type.SoundTable;
import wiki.creeper.harbor.core.api.ActivePack;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.MusicHold;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Aquarium theme (proposed): players inside the aquarium view box hear the aquarium track on the
 * music channel instead of the region music (balance.yml collection.aquarium.music, empty = off).
 * The track repeats at its length; leaving the building stops it and hands the channel back to the
 * region music. Main thread only.
 */
public final class AquariumMusic {

    private static final int PERIOD = 20;
    private static final int DEFAULT_LOOP = 2400;

    private final HarborApi api;
    private final Tasks tasks;
    private final Plugin plugin;
    private final Map<UUID, Long> restartAt = new HashMap<>();
    private @Nullable BukkitTask task;
    private long now;

    public AquariumMusic(HarborApi api, Tasks tasks, Plugin plugin) {
        this.api = api;
        this.tasks = tasks;
        this.plugin = plugin;
    }

    public void start() {
        task = tasks.timer(40, PERIOD, this::tick);
    }

    public void stop() {
        BukkitTask t = task;
        task = null;
        if (t != null) {
            t.cancel();
        }
        for (UUID uuid : Set.copyOf(restartAt.keySet())) {
            release(uuid);
        }
    }

    private void tick() {
        now += PERIOD;
        String music =
                api.content()
                        .snapshot()
                        .single(wiki.creeper.harbor.common.content.type.Balance.TYPE)
                        .string("collection.aquarium.music")
                        .orElse("harbor:music.aquarium");
        AquariumRules.Display d = api.content().snapshot().single(AquariumRules.TYPE).display();
        Box view = d.view();
        World world = d.enabled() ? Bukkit.getWorld(d.world()) : null;
        Set<UUID> inside = new HashSet<>();
        if (world != null && !view.isEmpty() && !music.isBlank()) {
            for (Player p : world.getPlayers()) {
                Location l = Locs.of(p);
                if (!view.contains(l.getX(), l.getY(), l.getZ())) {
                    continue;
                }
                UUID uuid = p.getUniqueId();
                inside.add(uuid);
                Long at = restartAt.get(uuid);
                if (at == null) {
                    if (MusicHold.held(uuid)) {
                        // Another module's music (a boss theme) is playing: do not cut it
                        inside.remove(uuid);
                        continue;
                    }
                    MusicHold.hold(plugin, uuid);
                }
                if (at == null || now >= at) {
                    p.stopSound(SoundStop.source(Sound.Source.MUSIC));
                    HarborSounds.play(
                            p, music, HarborSounds.Options.DEFAULT.withSource(Sound.Source.MUSIC));
                    restartAt.put(uuid, now + loopTicks(music));
                }
            }
        }
        for (UUID uuid : Set.copyOf(restartAt.keySet())) {
            if (!inside.contains(uuid)) {
                release(uuid);
            }
        }
    }

    private void release(UUID uuid) {
        restartAt.remove(uuid);
        MusicHold.release(plugin, uuid);
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) {
            p.stopSound(SoundStop.source(Sound.Source.MUSIC));
        }
    }

    /** Track length from the served pack, else sounds.yml loop, else the default. */
    private int loopTicks(String music) {
        int length = ActivePack.soundTicks(music).orElse(0);
        if (length > 0) {
            return length;
        }
        String name = music.startsWith("harbor:") ? music.substring("harbor:".length()) : music;
        int loop =
                api.content()
                        .snapshot()
                        .single(SoundTable.TYPE)
                        .event(name)
                        .map(SoundTable.Event::loopTicks)
                        .orElse(0);
        return loop > 0 ? loop : DEFAULT_LOOP;
    }
}
