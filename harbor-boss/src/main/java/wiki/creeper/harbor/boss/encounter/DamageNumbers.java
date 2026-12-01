package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Iterator;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import wiki.creeper.harbor.boss.content.BossFeel;

/**
 * Floating damage numbers at the harpoon hit point (proposed): a text display only the chosen
 * players see, popping in, rising and fading out, then removed. Displays are not persistent and
 * {@link #close} removes whatever is left, so none outlive the encounter. Main thread only.
 */
final class DamageNumbers {

    /**
     * Text opacities of the fade-out. Must never be the boss bus markers (0x2B, 0x2C), or the
     * pack's text shader would read the glyphs as bus data.
     */
    private static final byte[] FADE = {(byte) 210, (byte) 160, (byte) 110, (byte) 70};

    private final Encounter e;
    private final BossFeel feel;
    private final ArrayDeque<Num> live = new ArrayDeque<>();

    /** One number in flight. */
    private static final class Num {
        final TextDisplay d;
        final long born;
        final float size;

        Num(TextDisplay d, long born, float size) {
            this.d = d;
            this.born = born;
            this.size = size;
        }
    }

    DamageNumbers(Encounter e, BossFeel feel) {
        this.e = e;
        this.feel = feel;
    }

    /**
     * Spawns a number at a point for these players.
     *
     * @param size scale (1 = the hitter's own number)
     */
    void spawn(Location at, Component text, float size, Collection<Player> to, long now) {
        if (to.isEmpty()) {
            return;
        }
        while (live.size() >= feel.numbersMax()) {
            live.removeFirst().d.remove();
        }
        // Cosmetic jitter: not from the encounter random, so patterns stay reproducible
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location spot =
                at.clone()
                        .add(
                                (r.nextDouble() - 0.5) * 0.7,
                                (r.nextDouble() - 0.3) * 0.4,
                                (r.nextDouble() - 0.5) * 0.7);
        TextDisplay d =
                e.world.spawn(
                        spot,
                        TextDisplay.class,
                        t -> {
                            t.setPersistent(false);
                            t.setVisibleByDefault(false);
                            t.text(text);
                            t.setBillboard(Display.Billboard.CENTER);
                            t.setSeeThrough(true);
                            t.setShadowed(true);
                            t.setDefaultBackground(false);
                            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                            t.setBrightness(new Display.Brightness(15, 15));
                            t.setTransformation(pose(0, size * 0.4f));
                        });
        for (Player p : to) {
            p.showEntity(e.mgr.plugin(), d);
        }
        live.addLast(new Num(d, now, size));
    }

    /** Every tick: pop, rise, fade, remove. */
    void tick(long now) {
        int life = feel.numberTicks();
        float rise = (float) feel.numberRise();
        for (Iterator<Num> it = live.iterator(); it.hasNext(); ) {
            Num n = it.next();
            long age = now - n.born;
            if (age >= life || !n.d.isValid()) {
                n.d.remove();
                it.remove();
                continue;
            }
            if (age == 1) {
                move(n.d, 2, pose(0.15f, n.size * 1.35f));
            } else if (age == 3) {
                move(n.d, life - 4, pose(rise, n.size * 0.85f));
            }
            int fadeFrom = life * 3 / 5;
            if (age >= fadeFrom && (age - fadeFrom) % 2 == 0) {
                int step = (int) Math.min(FADE.length - 1, (age - fadeFrom) / 2);
                n.d.setTextOpacity(FADE[step]);
            }
        }
    }

    private static void move(TextDisplay d, int ticks, Transformation to) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(Math.max(1, ticks));
        d.setTransformation(to);
    }

    private static Transformation pose(float y, float scale) {
        return new Transformation(
                new Vector3f(0, y, 0),
                new AxisAngle4f(),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    /** Removes every number (encounter end). */
    void close() {
        for (Num n : live) {
            n.d.remove();
        }
        live.clear();
    }

    int entityCount() {
        return live.size();
    }
}
