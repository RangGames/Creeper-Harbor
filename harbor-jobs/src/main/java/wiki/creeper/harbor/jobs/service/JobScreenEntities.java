package wiki.creeper.harbor.jobs.service;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

/** Entities of the job selection screen, hidden from everyone until the viewer is shown them. */
final class JobScreenEntities {

    private JobScreenEntities() {}

    /** The viewer's own look on a still mannequin (when Model Engine is missing). */
    static Mannequin mannequin(Player player, Location at) {
        return at.getWorld()
                .spawn(
                        at,
                        Mannequin.class,
                        b -> {
                            b.setVisibleByDefault(false);
                            b.setPersistent(false);
                            b.setInvulnerable(true);
                            b.setGravity(false);
                            b.setSilent(true);
                            b.setAI(false);
                            b.setCollidable(false);
                            b.setImmovable(true);
                            b.setProfile(
                                    ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
                        });
    }

    /** Centred text without a background, above the character and facing the camera. */
    static TextDisplay label(Location stand, double height, float pitch, float scale) {
        Location at = stand.clone().add(0, height, 0);
        at.setPitch(pitch);
        return at.getWorld()
                .spawn(
                        at,
                        TextDisplay.class,
                        d -> {
                            d.setVisibleByDefault(false);
                            d.setPersistent(false);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setAlignment(TextDisplay.TextAlignment.CENTER);
                            d.setLineWidth(400);
                            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                            // Flat like the screen's buttons: no drop shadow
                            d.setShadowed(false);
                            d.setSeeThrough(false);
                            d.setBrightness(new Display.Brightness(15, 15));
                            d.setTransformation(
                                    new Transformation(
                                            new Vector3f(),
                                            new AxisAngle4f(),
                                            new Vector3f(scale, scale, scale),
                                            new AxisAngle4f()));
                        });
    }
}
