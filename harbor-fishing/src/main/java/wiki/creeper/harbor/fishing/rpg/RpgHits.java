package wiki.creeper.harbor.fishing.rpg;

import java.util.ArrayDeque;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;

/** Attacker-only impact cues. Animation uses the encounter clock, even after the last kill. */
final class RpgHits {
    private record Popup(TextDisplay text, int born, float side) {}

    private final ArrayDeque<Popup> active = new ArrayDeque<>();
    private final Plugin plugin;

    RpgHits(Plugin plugin) {
        this.plugin = plugin;
    }

    void show(Player player, Location at, int damage, boolean last) {
        float pitch = 0.95f + ThreadLocalRandom.current().nextFloat() * .15f;
        player.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, .75f, last ? .78f : pitch);
        player.playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, .42f, pitch * 1.1f);
        player.spawnParticle(Particle.SWEEP_ATTACK, at, 1, 0, 0, 0, 0);
        player.spawnParticle(Particle.CRIT, at, last ? 36 : 22, .23, .16, .23, .38);
        player.spawnParticle(Particle.ENCHANTED_HIT, at, last ? 20 : 10, .19, .14, .19, .28);
        player.spawnParticle(Particle.ELECTRIC_SPARK, at, last ? 10 : 5, .09, .06, .09, .18);
        if (last) {
            player.spawnParticle(Particle.SPLASH, at, 22, .28, .13, .28, .22);
            player.playSound(at, Sound.ENTITY_GENERIC_SPLASH, .55f, 1.3f);
        }
        while (active.size() >= 64) active.removeFirst().text().remove();
        float side = ThreadLocalRandom.current().nextBoolean() ? .46f : -.46f;
        TextDisplay text =
                player.getWorld()
                        .spawn(
                                at,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.setVisibleByDefault(false);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setDefaultBackground(false);
                                    t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                                    t.setShadowed(true);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.text(
                                            Component.text(
                                                    Integer.toString(damage),
                                                    last
                                                            ? NamedTextColor.GOLD
                                                            : NamedTextColor.WHITE,
                                                    TextDecoration.BOLD));
                                    var pose = t.getTransformation();
                                    pose.getTranslation().set(side, .03f, .24f);
                                    pose.getScale().set(last ? 1.55f : 1.15f);
                                    t.setTransformation(pose);
                                });
        player.showEntity(plugin, text);
        active.addLast(new Popup(text, Bukkit.getCurrentTick(), side));
    }

    void tick() {
        int now = Bukkit.getCurrentTick();
        active.removeIf(
                n -> {
                    int age = now - n.born();
                    var text = n.text();
                    if (age >= 14 || !text.isValid()) {
                        text.remove();
                        return true;
                    }
                    if (age > 0 && age <= 2) {
                        var pose = text.getTransformation();
                        pose.getTranslation().set(n.side() * 1.8f, .72f, .24f);
                        pose.getScale().mul(.7f);
                        text.setInterpolationDelay(0);
                        text.setInterpolationDuration(10);
                        text.setTransformation(pose);
                    } else if (age >= 8) {
                        text.setTextOpacity((byte) (35 * (14 - age)));
                    }
                    return false;
                });
    }

    void close() {
        active.forEach(n -> n.text().remove());
        active.clear();
    }
}
