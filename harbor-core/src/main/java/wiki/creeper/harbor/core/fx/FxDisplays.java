package wiki.creeper.harbor.core.fx;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;

/**
 * The three bus displays of one viewer: shared header and blocks, shared effect table (text opacity
 * {@link FxShared#OPACITY}) and the camera export glyphs (boss page opacity 43, slots 128..149: the
 * text shader fills them with the camera matrices, so the shared page works without a boss bus).
 * Only that viewer can see them. Main thread only.
 */
final class FxDisplays {

    static final Key FONT = Key.key("harbor", "fx");
    static final String GLYPH = "\uE000";

    /** Boss page opacity and its camera export slots (Harbor-Boss FxBus, pack text.vsh). */
    static final int EXPORT_OPACITY = 0x2B;

    /** Owner UUID of a bus display (see {@link FxShared#OWNER_KEY}). */
    static final NamespacedKey OWNER = new NamespacedKey("harbor", FxShared.OWNER_KEY);

    static final int EXPORT_BASE = 128;
    static final int EXPORT_END = 150;

    /** The bus glyphs are drawn this small: invisible even in third person. */
    private static final float BUS_SCALE = 0.002f;

    private static @Nullable Component exportText;

    private @Nullable TextDisplay globals;
    private @Nullable TextDisplay effects;
    private @Nullable TextDisplay export;
    private int sentGlobals = -1;
    private int sentEffects = -1;

    /** Moves the displays to the eye and sends what changed. */
    void push(Plugin plugin, Player p, Location eye, FxPage page) {
        globals = place(plugin, p, globals, eye, FxShared.OPACITY);
        effects = place(plugin, p, effects, eye, FxShared.OPACITY);
        boolean newExport = export == null || !export.isValid();
        export = place(plugin, p, export, eye, EXPORT_OPACITY);
        TextDisplay g = globals;
        if (g != null && sentGlobals != page.globalsVersion()) {
            g.text(text(page.globals(), FxPage.GLOBAL_SLOTS));
            sentGlobals = page.globalsVersion();
        }
        TextDisplay fx = effects;
        if (fx != null && sentEffects != page.effectsVersion()) {
            fx.text(text(page.effects(), null));
            sentEffects = page.effectsVersion();
        }
        TextDisplay x = export;
        if (x != null && newExport) {
            x.text(exportText());
        }
    }

    /** Removes the displays (they are not persistent either way). */
    void remove() {
        for (TextDisplay d : new TextDisplay[] {globals, effects, export}) {
            if (d != null) {
                d.remove();
            }
        }
        globals = null;
        effects = null;
        export = null;
        sentGlobals = -1;
        sentEffects = -1;
    }

    private TextDisplay place(
            Plugin plugin, Player p, @Nullable TextDisplay d, Location eye, int opacity) {
        if (d != null && d.isValid() && d.getWorld().equals(eye.getWorld())) {
            d.teleport(eye);
            return d;
        }
        if (d != null) {
            d.remove();
            sentGlobals = -1;
            sentEffects = -1;
        }
        TextDisplay made =
                eye.getWorld()
                        .spawn(
                                eye,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.setVisibleByDefault(false);
                                    t.getPersistentDataContainer()
                                            .set(
                                                    OWNER,
                                                    PersistentDataType.STRING,
                                                    p.getUniqueId().toString());
                                    t.setTextOpacity((byte) opacity);
                                    t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                                    t.setDefaultBackground(false);
                                    t.setShadowed(false);
                                    t.setSeeThrough(false);
                                    t.setLineWidth(1 << 15);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.setTeleportDuration(1);
                                    t.setTransformation(
                                            new Transformation(
                                                    new Vector3f(),
                                                    new AxisAngle4f(),
                                                    new Vector3f(BUS_SCALE, BUS_SCALE, BUS_SCALE),
                                                    new AxisAngle4f()));
                                });
        p.showEntity(plugin, made);
        return made;
    }

    /** Glyphs of values; slots[i] is the slot of values[i] (null = from FX_BASE on). */
    private static Component text(int[] values, int @Nullable [] slots) {
        TextComponent.Builder b = Component.text().font(FONT);
        for (int i = 0; i < values.length; i++) {
            int slot = slots == null ? FxShared.FX_BASE + i : slots[i];
            b.append(Component.text(GLYPH, TextColor.color(FxShared.glyph(slot, values[i]))));
        }
        return b.build();
    }

    private static Component exportText() {
        Component c = exportText;
        if (c == null) {
            TextComponent.Builder b = Component.text().font(FONT);
            for (int s = EXPORT_BASE; s < EXPORT_END; s++) {
                b.append(Component.text(GLYPH, TextColor.color(FxShared.glyph(s, 0))));
            }
            c = b.build();
            exportText = c;
        }
        return c;
    }
}
