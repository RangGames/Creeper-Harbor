package wiki.creeper.harbor.fishing.rpg;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.joml.Vector3f;
import wiki.creeper.harbor.core.api.GlyphText;

/** The panel and the lettering have separate depth planes but share a billboard anchor. */
final class CrabLabel {
    private static final Key FONT = Key.key("harbor", "crab_hp");
    private static final int ADVANCE = 47;
    private final TextDisplay panel;
    private final TextDisplay lettering;

    private final Component normal;
    private final Component returning;
    private CrabGuard.State state = CrabGuard.State.NORMAL;
    private int fill;

    CrabLabel(
            World world,
            Location feet,
            Component level,
            Component name,
            Component message,
            int pixels) {
        fill = pixels;
        normal = foreground(level, name);
        returning = normal.appendNewline().append(message);
        Location at = anchor(feet);
        panel = spawn(world, at, background(pixels), false);
        lettering = spawn(world, at, normal, true);
    }

    private static Location anchor(Location feet) {
        return feet.clone().add(0, .75, 0);
    }

    // CENTER applies the camera rotation to local +Z. Half a text pixel keeps the glyphs
    // in front even at oblique camera angles without making them visible through walls.
    static Vector3f offset(boolean foreground) {
        return new Vector3f(0, 0, foreground ? .0125f : 0);
    }

    private static TextDisplay spawn(World world, Location at, Component text, boolean foreground) {
        return world.spawn(
                at,
                TextDisplay.class,
                t -> {
                    t.setPersistent(false);
                    t.setTeleportDuration(CrabMotion.PERIOD);
                    t.setBillboard(Display.Billboard.CENTER);
                    t.setDefaultBackground(false);
                    t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                    t.setShadowed(false);
                    // Match player tags: use local light and write depth on both layers.
                    t.setSeeThrough(false);
                    var transform = t.getTransformation();
                    transform.getTranslation().set(offset(foreground));
                    t.setTransformation(transform);
                    t.text(text);
                });
    }

    private static Component space(float advance) {
        return Component.text(GlyphText.space(advance)).font(GlyphText.SPACE_FONT);
    }

    static Component background(int pixels) {
        return Component.text("\ue100\n" + Character.toString(0xe000 + pixels)).font(FONT);
    }

    // Keep both rows on both displays so the client computes identical vertical anchors.
    static Component foreground(Component level, Component name) {
        float levelWidth = GlyphText.width(level);
        float nameWidth = GlyphText.width(name);
        float levelStart = Math.round(9 - levelWidth) / 2f;
        float nameStart = 11 + Math.round(35 - nameWidth) / 2f;
        return Component.empty()
                .append(space(levelStart))
                .append(level)
                .append(space(nameStart - levelStart - levelWidth))
                .append(name)
                .append(space(ADVANCE - nameStart - nameWidth))
                .appendNewline()
                .append(space(ADVANCE));
    }

    static Component background(int pixels, CrabGuard.State state) {
        if (state == CrabGuard.State.NORMAL) return background(pixels);
        Component bar = Component.text("\ue100\n" + Character.toString(0xe040 + pixels)).font(FONT);
        return state == CrabGuard.State.RETURNING
                ? bar.appendNewline().append(space(ADVANCE))
                : bar;
    }

    void health(int pixels, CrabGuard.State next) {
        if (fill == pixels && state == next) return;
        if (state != next) lettering.text(next == CrabGuard.State.RETURNING ? returning : normal);
        state = next;
        fill = pixels;
        panel.text(background(pixels, next));
    }

    void moveTo(Location feet) {
        Location at = anchor(feet);
        var _ = panel.teleport(at);
        var _ = lettering.teleport(at);
    }

    boolean isValid() {
        return panel.isValid() && lettering.isValid();
    }

    void remove() {
        panel.remove();
        lettering.remove();
    }
}
