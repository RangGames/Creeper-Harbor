package wiki.creeper.harbor.social.piano;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.task.Tasks;

final class PianoBeat {
    private @Nullable BukkitTask metronome;
    private int beat;

    void start(Tasks tasks, Player player, int bpm) {
        metronome =
                tasks.timer(
                        1,
                        1200 / bpm,
                        () -> {
                            if (!player.isOnline()) {
                                stop();
                                return;
                            }
                            boolean accent = beat++ % 4 == 0;
                            player.playSound(
                                    Sound.sound(
                                            Key.key("minecraft", "block.note_block.hat"),
                                            Sound.Source.RECORD,
                                            accent ? 0.35f : 0.2f,
                                            accent ? 1.6f : 1f));
                        });
    }

    void stop() {
        if (metronome != null) metronome.cancel();
        metronome = null;
    }
}
