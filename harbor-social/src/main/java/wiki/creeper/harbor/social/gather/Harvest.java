package wiki.creeper.harbor.social.gather;

import java.util.Objects;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.social.gather.GatherRules.Kind;

/** A single player's harvest. Its timer is a private billboard, not a block or a hitbox. */
record Harvest(Block site, Kind kind, Location start, int began, int duration, TextDisplay timer) {
    private static final Key HUD = Key.key("harbor", "hud");
    private static final TextColor TIMER = TextColor.color(0xFEFDF8);

    static Harvest begin(Plugin plugin, Player p, Block site, Kind kind, int duration) {
        Location anchor = site.getLocation().add(.5, 1.14, .5);
        TextDisplay display =
                site.getWorld()
                        .spawn(
                                anchor,
                                TextDisplay.class,
                                t -> {
                                    t.setVisibleByDefault(false);
                                    t.setPersistent(false);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.setDefaultBackground(false);
                                    t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                                    // Reserved RGBA marker for the harvest glyph in text.vsh.
                                    t.setTextOpacity((byte) 253);
                                    t.setShadowed(false);
                                    t.setSeeThrough(false);
                                    t.text(label(0, duration));
                                });
        p.showEntity(plugin, display);
        return new Harvest(
                site,
                kind,
                Objects.requireNonNull(p.getLocation()),
                Bukkit.getCurrentTick(),
                duration,
                display);
    }

    private static Component label(int elapsed, int duration) {
        char glyph = (char) (0xe140 + GatherRules.timerFrame(elapsed, duration));
        return Component.text(String.valueOf(glyph), TIMER).font(HUD);
    }

    boolean nearby(Player p) {
        return timer.isValid()
                && p.getWorld().equals(site.getWorld())
                && start.distanceSquared(p.getLocation()) <= 2.25
                && site.getWorld().isChunkLoaded(site.getX() >> 4, site.getZ() >> 4);
    }

    boolean complete(Player player) {
        int elapsed = Bukkit.getCurrentTick() - began;
        if (elapsed >= duration) return true;
        timer.text(label(elapsed, duration));
        // The gathering task runs every two ticks, on either phase of the server clock.
        if (elapsed >= 12 && elapsed % 12 < 2)
            GatherEffects.stroke(player, this, (float) elapsed / duration);
        return false;
    }
}
