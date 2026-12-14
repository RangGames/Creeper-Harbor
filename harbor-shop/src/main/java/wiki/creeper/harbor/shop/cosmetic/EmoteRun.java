package wiki.creeper.harbor.shop.cosmetic;

import java.util.Map;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;

/** One emote being played by one player (EmoteManager, main thread only). */
final class EmoteRun {

    final Player player;
    final String motion;

    /** Where the player stood when the emote began (sit seat, nap wake-up check). */
    final Location origin;

    /** Ticks the motion lasts before it ends on its own. */
    final int length;

    @Nullable BukkitTask task;

    /** big_catch: the lifted fish. */
    @Nullable ItemDisplay prop;

    /** think · nap: the mark floating above the head. */
    @Nullable TextDisplay mark;

    /** think: what the mark turns into when the idea comes. */
    @Nullable Component markNext;

    /** sit · nap: the invisible seat the player rides. */
    @Nullable ItemDisplay seat;

    /** nap: the Mannequin lying in the player's place. */
    @Nullable Mannequin body;

    /** taunt: the Model Engine body dancing in the player's place (null: vanilla stand-in). */
    @Nullable EmoteBody model;

    /** nap: what the Mannequin wears (the player's outfit looks). */
    Function<Player, Map<EquipmentSlot, ItemStack>> looks = p -> Map.of();

    /** Posed motions: what the Model Engine body holds and wears (the player's, kept current). */
    Function<Player, OutfitManager.@Nullable BodyItems> bodyItems = p -> null;

    int tick;

    EmoteRun(Player player, String motion, Location origin, int length) {
        this.player = player;
        this.motion = motion;
        this.origin = origin;
        this.length = length;
    }

    /** Motions that last until the player moves (or stands up) rather than a fixed time. */
    boolean held() {
        return motion.equals("sit") || motion.equals("nap");
    }
}
