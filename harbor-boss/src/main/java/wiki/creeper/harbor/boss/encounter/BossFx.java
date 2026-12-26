package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.Geometry;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;

/**
 * Shader presentation of one encounter (boss page of the resource pack post effect {@code
 * harbor:fx}, proposed). Every viewer gets the post effect and two text displays at their eyes that
 * carry the {@link FxBus} slots (globals every tick, effects when they change); only that viewer
 * can see them. The shader draws telegraph decals on the real ground, impacts, the boss glow, mist
 * and screen effects from that data.
 *
 * <p>Viewers with presentation intensity 0 (/낚시 설정, the same setting as the fishing and ambience
 * post effects) get no shader and see the plain glass telegraph tiles instead; everyone else sees
 * no tiles (the decal replaces them, the edge particles stay). Main thread only.
 */
final class BossFx {

    /** Core FxService hold reason: Core keeps the shared post effect {@code harbor:fx} on. */
    static final String HOLD = "boss";

    static final Key FONT = Key.key("harbor", "fx");
    static final String GLYPH = "";

    private static final int INTENSITY_REFRESH = 40;

    /** The bus glyphs are drawn this small: invisible even in third person. */
    private static final float BUS_SCALE = 0.002f;

    private final Encounter e;

    /** Shader HUD (boss bar, combo, result card) on the shared page. */
    final BossHud hud;

    /** Harpoon hit feedback (hit-stop, flinch, shakes, combo flash, damage numbers). */
    final HitFeedback feedback;

    /** Shader HUD prompts in place of subtitles (proposed). */
    final BossPrompts prompts;

    private final FxBus bus = new FxBus();
    private final Effect[] effects = new Effect[FxBus.FX_MAX];
    private int version;
    private @Nullable Component effectText;
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private boolean closed;

    /** One effect slot. */
    private static final class Effect {
        final int[] v = new int[FxBus.FX_STRIDE];
        @Nullable Object owner;
        long until;
        boolean impact;
    }

    /** One viewer's bus and settings. */
    private static final class Viewer {
        @Nullable TextDisplay globals;
        @Nullable TextDisplay effects;
        int @Nullable [] sent;
        int sentVersion = -1;
        int sentPersonal = -1;
        int intensity = 2;
        long intensityAt = Long.MIN_VALUE;
        int hit = FxBus.NEVER;
        int seq;
        int mud = FxBus.NEVER;
        boolean post;
    }

    BossFx(Encounter e) {
        this.e = e;
        this.hud = new BossHud(e);
        this.feedback = new HitFeedback(e, this);
        this.prompts = new BossPrompts(e);
    }

    // ------------------------------------------------------------------ Tick

    /** Called every tick while the encounter runs (after launch). */
    void tick(long now) {
        if (closed) {
            return;
        }
        long gt = e.world.getGameTime();
        for (int i = 0; i < effects.length; i++) {
            Effect fx = effects[i];
            if (fx != null && gt >= fx.until) {
                effects[i] = null;
                changed();
            }
        }
        updateGlobals();
        hud.tick();
        feedback.tick(now);
        Set<UUID> seen = new HashSet<>();
        for (Player p : e.viewers()) {
            seen.add(p.getUniqueId());
            Viewer v = viewers.computeIfAbsent(p.getUniqueId(), u -> new Viewer());
            if (v.intensityAt == Long.MIN_VALUE || now - v.intensityAt >= INTENSITY_REFRESH) {
                v.intensityAt = now;
                v.intensity = intensity(p);
            }
            if (v.intensity <= 0) {
                detach(p, v);
                continue;
            }
            attach(p, v);
            push(p, v, gt);
        }
        for (var it = viewers.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!seen.contains(entry.getKey())) {
                detach(Bukkit.getPlayer(entry.getKey()), entry.getValue());
                it.remove();
            }
        }
    }

    private void updateGlobals() {
        Location o = e.center;
        int ox = o.getBlockX();
        int oy = o.getBlockY();
        int oz = o.getBlockZ();
        bus.setInt(FxBus.ORIGIN_X, ox);
        bus.setInt(FxBus.ORIGIN_Y, oy);
        bus.setInt(FxBus.ORIGIN_Z, oz);
        Location boss = e.bossRig.location();
        bus.set(FxBus.BOSS_X, FxBus.pos(boss.getX() - ox));
        bus.set(FxBus.BOSS_Y, FxBus.pos(boss.getY() - oy));
        bus.set(FxBus.BOSS_Z, FxBus.pos(boss.getZ() - oz));
        bus.set(FxBus.BOSS_SIZE, FxBus.len(e.bossRig.radius()));
        bus.set(FxBus.BOSS_YAW, FxBus.angle(Math.toRadians(-boss.getYaw())));
        // The boss theme, or the one a counter stage switched to (proposed)
        BossDef.FxTheme theme = e.patterns.stages.theme();
        int flags = 0;
        var state = e.fight.state();
        if (state.fighting()) {
            flags |= FxBus.F_FIGHT;
        }
        if (state == wiki.creeper.harbor.boss.api.EncounterState.HOOK) {
            flags |= FxBus.F_HOOK;
        }
        if (e.combat.weakExposed()) {
            flags |= FxBus.F_WEAK;
        }
        if (!e.catfish.enabled()
                && state == wiki.creeper.harbor.boss.api.EncounterState.FINAL_TUG) {
            flags |= FxBus.F_TUG;
        }
        if (e.patterns.enraged()) {
            flags |= FxBus.F_ENRAGED;
        }
        if (theme.mist()) {
            flags |= FxBus.F_MIST;
        }
        if (theme.aura()) {
            flags |= FxBus.F_AURA;
        }
        bus.set(FxBus.FLAGS, flags);
        bus.set(FxBus.HP, FxBus.ratio(e.fight.hpRatio()));
        bus.set(FxBus.HULL, FxBus.ratio((double) e.fight.hull() / e.fight.hullMax()));
        bus.set(FxBus.HEAT, FxBus.ratio(ReworkHooks.tugHeat(e, e.mgr.now())));
        bus.set(FxBus.COLOR_A, FxBus.rgb565(theme.primary()));
        bus.set(FxBus.COLOR_B, FxBus.rgb565(theme.secondary()));
        bus.set(FxBus.COLOR_WARN, FxBus.rgb565(theme.warning()));
        bus.set(FxBus.GRADE, FxBus.ratio(theme.grade()));
        bus.set(FxBus.WATER_Y, FxBus.pos(0.9));
        bus.set(FxBus.ARENA_R, FxBus.len(e.radius));
    }

    private void attach(Player p, Viewer v) {
        if (!v.post) {
            v.post = true;
            e.mgr.api().fx().hold(p, HOLD);
        }
        Location eye = p.getEyeLocation();
        TextDisplay globals = place(p, v.globals, eye);
        TextDisplay effectsDisplay = place(p, v.effects, eye);
        if (!globals.equals(v.globals)) v.sent = null;
        if (!effectsDisplay.equals(v.effects)) v.sentVersion = -1;
        v.globals = globals;
        v.effects = effectsDisplay;
    }

    private TextDisplay place(Player p, @Nullable TextDisplay d, Location eye) {
        if (d != null && d.isValid() && d.getWorld().equals(eye.getWorld())) {
            // The client billboards the page. Looking around does not move it.
            if (d.getX() != eye.getX() || d.getY() != eye.getY() || d.getZ() != eye.getZ()) {
                d.teleport(eye);
            }
            return d;
        }
        if (d != null) {
            d.remove();
        }
        TextDisplay made =
                eye.getWorld()
                        .spawn(
                                eye,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.setVisibleByDefault(false);
                                    t.setTextOpacity((byte) FxBus.OPACITY);
                                    // Only the owner may track it (Core FxManager.onTrack)
                                    t.getPersistentDataContainer()
                                            .set(
                                                    new NamespacedKey("harbor", FxShared.OWNER_KEY),
                                                    PersistentDataType.STRING,
                                                    p.getUniqueId().toString());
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
        p.showEntity(e.mgr.plugin(), made);
        return made;
    }

    private void push(Player p, Viewer v, long gt) {
        int[] now = bus.snapshot();
        now[FxBus.ST_HIT] = v.hit;
        now[FxBus.ST_MUD] = v.mud;
        feedback.personalize(p.getUniqueId(), now, gt);
        int intensity = Math.clamp(v.intensity, 0, 2);
        now[FxBus.FLAGS] = (now[FxBus.FLAGS] | (intensity << FxBus.F_INTENSITY_SHIFT)) & 0xFFFF;
        TextDisplay g = v.globals;
        int[] sent = v.sent;
        now[FxBus.SEQ] = v.seq;
        if (g != null && (sent == null || !sameGlobals(sent, now))) {
            v.seq = (v.seq + 1) & 0xFFFF;
            now[FxBus.SEQ] = v.seq;
            g.text(text(now, 0, FxBus.GLOBALS));
            v.sent = now;
        }
        TextDisplay fx = v.effects;
        UUID id = p.getUniqueId();
        int personal = feedback.personalKey(id) * 31 + prompts.key(id);
        if (fx != null && (v.sentVersion != version || v.sentPersonal != personal)) {
            fx.text(prompts.append(id, feedback.withPersonal(id, effectText())));
            v.sentVersion = version;
            v.sentPersonal = personal;
        }
    }

    private static boolean sameGlobals(int[] a, int[] b) {
        for (int i = 0; i < FxBus.GLOBALS; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    private Component effectText() {
        Component c = effectText;
        if (c != null) {
            return c;
        }
        for (int i = 0; i < effects.length; i++) {
            Effect fx = effects[i];
            int base = FxBus.fx(i);
            for (int k = 0; k < FxBus.FX_STRIDE; k++) {
                bus.set(base + k, fx == null ? 0 : fx.v[k]);
            }
        }
        int[] all = bus.snapshot();
        TextComponent.Builder b = Component.text().font(FONT);
        appendEffects(b, all);
        for (int s = FxBus.EXPORT_BASE; s < FxBus.SLOTS; s++) {
            b.append(Component.text(GLYPH, TextColor.color(FxBus.glyph(s, 0))));
        }
        c = b.build();
        effectText = c;
        return c;
    }

    static void appendEffects(TextComponent.Builder b, int[] values) {
        // The boss shader tests the low byte of each kind before reading the other fields.
        // Keep the explicit zero to erase the previous effect at its original address.
        for (int i = 0; i < FxBus.FX_MAX; i++) {
            int base = FxBus.fx(i);
            int size = (values[base + FxBus.FX_KIND] & 255) == 0 ? 1 : FxBus.FX_STRIDE;
            appendGlyphs(b, values, base, base + size);
        }
        appendGlyphs(b, values, FxBus.IMPACT_BASE, FxBus.SHARED_END);
    }

    private static Component text(int[] values, int from, int to) {
        TextComponent.Builder b = Component.text().font(FONT);
        appendGlyphs(b, values, from, to);
        return b.build();
    }

    private static void appendGlyphs(TextComponent.Builder b, int[] values, int from, int to) {
        for (int s = from; s < to; s++) {
            b.append(Component.text(GLYPH, TextColor.color(FxBus.glyph(s, values[s]))));
        }
    }

    private void detach(@Nullable Player p, Viewer v) {
        if (v.globals != null) {
            v.globals.remove();
            v.globals = null;
        }
        if (v.effects != null) {
            v.effects.remove();
            v.effects = null;
        }
        v.sent = null;
        v.sentVersion = -1;
        if (v.post && p != null && p.isOnline()) {
            e.mgr.api().fx().release(p, HOLD);
        }
        v.post = false;
    }

    /**
     * The viewer's presentation intensity for the boss page: 0 when they have shader effects off or
     * turned the boss option off in /설정 (then they get the glass tiles and no hold).
     */
    private int intensity(Player p) {
        FxService fx = e.mgr.api().fx();
        return fx.enabled(p, FxOption.BOSS) ? fx.intensity(p) : 0;
    }

    // ------------------------------------------------------------------ Tiles

    /**
     * Whether a viewer should see the plain glass telegraph tiles: they have no shader (intensity 0
     * or not registered yet as a shader viewer).
     */
    boolean tiles(Player p) {
        Viewer v = viewers.get(p.getUniqueId());
        return v == null || v.intensity <= 0;
    }

    // ------------------------------------------------------------------ Events

    /** A telegraph was laid. */
    void telegraph(Telegraph t) {
        if (closed) {
            return;
        }
        long gt = e.world.getGameTime();
        Effect fx = claim(false);
        fill(
                fx,
                t.area,
                t.floorY,
                BossFxStyles.style(t.pattern.fx().telegraph()),
                BossFxStyles.kind(t.area.shape()));
        fx.v[FxBus.FX_START] = FxBus.stamp(gt);
        fx.v[FxBus.FX_TICKS] = Math.clamp(t.end - t.start, 1, 0xFFFF);
        fx.v[FxBus.FX_COLOR] = FxBus.rgb565(color(t.pattern));
        fx.owner = t;
        fx.until = gt + (t.end - t.start) + 2;
        changed();
    }

    /** A telegraph resolved: its decal goes, the impact plays. */
    void resolved(Telegraph t) {
        if (closed) {
            return;
        }
        for (int i = 0; i < effects.length; i++) {
            if (effects[i] != null && effects[i].owner == t) {
                effects[i] = null;
            }
        }
        BossDef.PatternFx pf = t.pattern.fx();
        if (pf.impact() != BossDef.ImpactStyle.NONE && pf.impactTicks() > 0) {
            long gt = e.world.getGameTime();
            Effect fx = claim(true);
            fill(fx, t.area, t.floorY, BossFxStyles.style(pf.impact()), FxBus.K_IMPACT);
            fx.v[FxBus.FX_START] = FxBus.stamp(gt);
            fx.v[FxBus.FX_TICKS] = pf.impactTicks();
            fx.v[FxBus.FX_COLOR] = FxBus.rgb565(color(t.pattern));
            fx.impact = true;
            fx.until = gt + pf.impactTicks() + 2;
        }
        changed();
    }

    /**
     * Counter stage entered (proposed): a surge in the new theme color rolls out from the boss over
     * the whole arena (light pillar, expanding wall, sky flash in the shader).
     */
    void stageSurge(int rgb, int ticks) {
        if (closed) {
            return;
        }
        long gt = e.world.getGameTime();
        Location b = e.bossRig.location();
        Geometry.Area area =
                new Geometry.Area(
                        BossDef.Shape.CIRCLE, b.getX(), b.getZ(), 0, 1, e.radius, 0, 0, 0);
        Effect fx = claim(true);
        fill(fx, area, e.deckSpawn().getY(), FxBus.I_SURGE, FxBus.K_IMPACT);
        fx.v[FxBus.FX_START] = FxBus.stamp(gt);
        fx.v[FxBus.FX_TICKS] = ticks;
        fx.v[FxBus.FX_COLOR] = FxBus.rgb565(rgb);
        fx.until = gt + ticks + 2;
        changed();
    }

    /** A telegraph was cancelled (the boss was staggered): its decal goes, no impact. */
    void cancelled(Telegraph t) {
        for (int i = 0; i < effects.length; i++) {
            if (effects[i] != null && effects[i].owner == t) {
                effects[i] = null;
            }
        }
        changed();
    }

    /**
     * Shape fields of an effect. FX_KIND: kind (bits 0-7), style ordinal (8-11), shape kind (12-15,
     * so an impact keeps the telegraph's shape).
     */
    private void fill(Effect fx, Geometry.Area a, double floorY, int style, int kind) {
        int ox = e.center.getBlockX();
        int oy = e.center.getBlockY();
        int oz = e.center.getBlockZ();
        int shape = BossFxStyles.kind(a.shape());
        fx.v[FxBus.FX_KIND] = (kind & 0xFF) | ((style & 0x0F) << 8) | ((shape & 0x0F) << 12);
        fx.v[FxBus.FX_X] = FxBus.pos(a.ox() - ox);
        fx.v[FxBus.FX_Z] = FxBus.pos(a.oz() - oz);
        fx.v[FxBus.FX_Y] = FxBus.pos(floorY - oy);
        fx.v[FxBus.FX_DIR] = FxBus.angle(Math.atan2(a.dirX(), a.dirZ()));
        switch (a.shape()) {
            case CIRCLE -> {
                fx.v[FxBus.FX_SIZE] = FxBus.len(a.size());
                fx.v[FxBus.FX_AUX] = 0;
            }
            case RING -> {
                fx.v[FxBus.FX_SIZE] = FxBus.len(a.size());
                fx.v[FxBus.FX_AUX] = FxBus.len(a.inner());
            }
            case LINE -> {
                fx.v[FxBus.FX_SIZE] = FxBus.len(a.size() / 2);
                fx.v[FxBus.FX_AUX] = FxBus.len(a.length());
            }
            case CONE -> {
                fx.v[FxBus.FX_SIZE] = FxBus.len(a.size());
                fx.v[FxBus.FX_AUX] =
                        Math.clamp(Math.round(Math.toDegrees(a.halfAngle()) * 100), 0, 18000);
            }
        }
    }

    private int color(BossDef.PatternDef p) {
        int c = p.fx().color();
        return c >= 0 ? c : e.def.fx().warning();
    }

    /** A free slot; else the oldest impact, else the telegraph ending soonest. */
    private Effect claim(boolean impact) {
        int pick = -1;
        for (int i = 0; i < effects.length; i++) {
            if (effects[i] == null) {
                pick = i;
                break;
            }
        }
        if (pick < 0) {
            long best = Long.MAX_VALUE;
            for (int i = 0; i < effects.length; i++) {
                Effect fx = effects[i];
                long score = (fx.impact ? 0 : 1L << 40) + fx.until;
                if (score < best) {
                    best = score;
                    pick = i;
                }
            }
        }
        Effect fx = new Effect();
        fx.impact = impact;
        effects[pick] = fx;
        return fx;
    }

    private void changed() {
        version++;
        effectText = null;
    }

    /** A member took a pattern hit (mud: mud splashed on their screen). */
    void playerHit(UUID player, boolean mud) {
        Viewer v = viewers.get(player);
        if (v == null) {
            return;
        }
        int s = FxBus.stamp(e.world.getGameTime());
        v.hit = s;
        if (mud) {
            v.mud = s;
        }
    }

    /** Screen shake for everyone (0..1). */
    void shake(double power) {
        bus.set(FxBus.ST_SHAKE, FxBus.stamp(e.world.getGameTime()));
        bus.set(FxBus.SHAKE, FxBus.ratio(power));
    }

    /** Phase change, enrage or a tug-of-war round won. */
    void phase() {
        bus.set(FxBus.ST_PHASE, FxBus.stamp(e.world.getGameTime()));
    }

    void weakOpened() {
        bus.set(FxBus.ST_WEAK, FxBus.stamp(e.world.getGameTime()));
    }

    void roar() {
        bus.set(FxBus.ST_ROAR, FxBus.stamp(e.world.getGameTime()));
    }

    void bossHit(boolean weak) {
        int s = FxBus.stamp(e.world.getGameTime());
        bus.set(FxBus.ST_BOSS_HIT, s);
        if (weak) {
            bus.set(FxBus.ST_WEAK_HIT, s);
        }
    }

    /** Sets a shared effect slot (hit points, HitFeedback) and resends the effects. */
    void slot(int slot, int value) {
        bus.set(slot, value);
        changed();
    }

    /** Heavy stagger flash and impact frame for everyone (HitFeedback.groggyStart). */
    void stagger() {
        slot(FxBus.ST_STAGGER, FxBus.stamp(e.world.getGameTime()));
    }

    /** Removes all bus displays and post effects (encounter end). */
    void close() {
        prompts.clearAll();
        hud.close();
        feedback.close();
        closed = true;
        for (var entry : new ArrayList<>(viewers.entrySet())) {
            detach(Bukkit.getPlayer(entry.getKey()), entry.getValue());
        }
        viewers.clear();
    }

    /** Bus displays alive (debug, entity budget). */
    int entityCount() {
        int n = feedback.entityCount();
        for (Viewer v : viewers.values()) {
            n += (v.globals != null ? 1 : 0) + (v.effects != null ? 1 : 0);
        }
        return n;
    }
}
