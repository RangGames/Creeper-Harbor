package wiki.creeper.harbor.mahjong;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.mahjong.engine.Cue;

/** Table sounds (mahjong:mj.*) per game cue. */
final class TableSounds {

    private TableSounds() {}

    static void cue(Table t, Cue cue, int seat) {
        switch (cue) {
            case DRAW -> {
                Session s = t.seats[seat];
                if (s != null) {
                    play(s, "draw", 0.6f);
                }
            }
            case DISCARD -> playAll(t, "dahai", 1f);
            case RIICHI -> playAll(t, "riichi", 1f);
            case STICK -> playAll(t, "stick", 0.8f);
            case CHI -> playAll(t, "chi", 1f);
            case PON -> playAll(t, "pon", 1f);
            case KAN -> playAll(t, "kan", 1f);
            case FLIP -> playAll(t, "flip", 0.7f);
            case RON -> playAll(t, "ron", 1f);
            case TSUMO -> playAll(t, "tsumo", 1f);
            case WIN -> playAll(t, "win", 0.8f);
            case END -> playAll(t, "win", 0.8f);
            case DRAW_GAME -> playAll(t, "ryuu", 1f);
            case ROUND -> playAll(t, "start", 1f);
        }
    }

    private static void playAll(Table t, String name, float volume) {
        for (Session s : t.seats) {
            if (s != null) {
                play(s, name, volume);
            }
        }
    }

    private static void play(Session s, String name, float volume) {
        Player p = Bukkit.getPlayer(s.id);
        if (p != null) {
            p.playSound(
                    Sound.sound(Key.key("mahjong", "mj." + name), Sound.Source.MASTER, volume, 1f),
                    Sound.Emitter.self());
        }
    }
}
