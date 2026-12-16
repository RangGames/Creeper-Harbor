package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.SoundTable;
import wiki.creeper.harbor.core.api.ActivePack;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.MusicHold;

/**
 * Boss theme (presentation.music) for the whole fight (proposed): played on the music channel to
 * every present member from the intro, restarted when the track ends, and stopped when the member
 * leaves the arena or the fight ends. While it plays, Boss holds the player's music channel (Core
 * {@link MusicHold}) so World's region music steps aside. Main thread only.
 */
final class BossMusic {

    private static final int PERIOD = 10;

    /** Restart interval without a pack length or sounds.yml loop (proposed). */
    private static final int DEFAULT_LOOP = 3000;

    private final Encounter e;
    private final Map<UUID, Long> restartAt = new HashMap<>();
    private @Nullable BukkitTask task;
    private @Nullable String key;

    BossMusic(Encounter e) {
        this.e = e;
    }

    /** Starts the theme (intro). No-op without presentation.music. */
    void start() {
        key = e.def.presentation().music();
        if (key == null || task != null) {
            return;
        }
        task = e.mgr.tasks().timer(0, PERIOD, this::tick);
    }

    private void tick() {
        if (e.catfish.enabled()
                && e.patterns.enraged()
                && !"harbor:boss.green_thunder_fish".equals(key)) {
            key = "harbor:boss.green_thunder_fish";
            restartAt.replaceAll((id, time) -> 0L);
        }
        String music = key;
        if (music == null || e.fight.state().ended()) {
            stop();
            return;
        }
        long now = e.mgr.now();
        Set<UUID> want = new HashSet<>();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present()) {
                continue;
            }
            want.add(m.uuid);
            Long at = restartAt.get(m.uuid);
            if (at == null || now >= at) {
                if (at == null) {
                    MusicHold.hold(e.mgr.plugin(), m.uuid);
                }
                p.stopSound(SoundStop.source(Sound.Source.MUSIC));
                HarborSounds.play(
                        p, music, HarborSounds.Options.DEFAULT.withSource(Sound.Source.MUSIC));
                restartAt.put(m.uuid, now + loopTicks(music));
            }
        }
        for (UUID uuid : Set.copyOf(restartAt.keySet())) {
            if (!want.contains(uuid)) {
                release(uuid);
            }
        }
    }

    /** Stops the theme for everyone (fight over). */
    void stop() {
        BukkitTask t = task;
        task = null;
        if (t != null) {
            t.cancel();
        }
        for (UUID uuid : Set.copyOf(restartAt.keySet())) {
            release(uuid);
        }
    }

    private void release(UUID uuid) {
        restartAt.remove(uuid);
        MusicHold.release(e.mgr.plugin(), uuid);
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
                e.mgr.api()
                        .content()
                        .snapshot()
                        .single(SoundTable.TYPE)
                        .event(name)
                        .map(SoundTable.Event::loopTicks)
                        .orElse(0);
        return loop > 0 ? loop : DEFAULT_LOOP;
    }
}
