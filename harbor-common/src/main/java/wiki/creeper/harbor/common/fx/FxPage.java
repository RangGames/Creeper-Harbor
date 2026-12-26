package wiki.creeper.harbor.common.fx;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * One viewer's shared bus page ({@link FxShared}): domain block values, positions kept in world
 * coordinates, the timed effect table and the origin everything is encoded against. Uses no server
 * API (Core FxManager puts it on the viewer's displays). Not thread safe: main thread only.
 */
public final class FxPage {

    /** Re-anchor the origin when the viewer is this far (blocks, horizontal) from it. */
    static final double REANCHOR = 512.0;

    /**
     * Slots sent with the header display: header, domain blocks, the HUD block, the update sequence
     * and the graphics options.
     */
    public static final int[] GLOBAL_SLOTS = globalSlots();

    private static int[] globalSlots() {
        int[] out = new int[FxShared.GLOBALS + FxShared.HUD_SIZE + 2];
        for (int i = 0; i < FxShared.GLOBALS; i++) {
            out[i] = i;
        }
        for (int i = 0; i < FxShared.HUD_SIZE; i++) {
            out[FxShared.GLOBALS + i] = FxShared.HUD_BASE + i;
        }
        out[out.length - 2] = FxShared.SEQ;
        out[out.length - 1] = FxShared.OPTIONS;
        return out;
    }

    private final int[] values = new int[FxShared.SLOTS];
    private final Map<Integer, double[]> positions = new HashMap<>();
    private final Row[] rows = new Row[FxShared.FX_MAX];
    private boolean anchored;
    private int ox;
    private int oy;
    private int oz;
    private int globalsVersion;
    private int sequencedVersion = -1;
    private int effectsVersion;

    /** One effect row in world coordinates. */
    private static final class Row {
        int kind;
        double x;
        double y;
        double z;
        double size;
        double aux;
        double dir;
        int start;
        int ticks;
        int color;
        long until;
        long added;
    }

    public FxPage() {
        values[FxShared.MAGIC] = FxShared.MAGIC_VALUE;
        values[FxShared.OPTIONS] = FxShared.O_ALL;
    }

    // ------------------------------------------------------------------ Origin

    /**
     * Anchors the origin at the viewer's block when unset or too far.
     *
     * @return true when the origin moved (everything was re-encoded)
     */
    public boolean anchor(double x, double y, double z) {
        if (anchored && Math.abs(x - ox) < REANCHOR && Math.abs(z - oz) < REANCHOR) {
            return false;
        }
        anchored = true;
        ox = (int) Math.floor(x);
        oy = (int) Math.floor(y);
        oz = (int) Math.floor(z);
        setInt(FxShared.ORIGIN_X, ox);
        setInt(FxShared.ORIGIN_Y, oy);
        setInt(FxShared.ORIGIN_Z, oz);
        for (Map.Entry<Integer, double[]> e : positions.entrySet()) {
            encodePos(e.getKey(), e.getValue());
        }
        globalsVersion++;
        effectsVersion++;
        return true;
    }

    /** Forgets the origin (world change): the next {@link #anchor} sets it again. */
    public void unanchor() {
        anchored = false;
    }

    public boolean anchored() {
        return anchored;
    }

    // ------------------------------------------------------------------ Header

    /** Core's header values: flags (intensity, weather; domain bits are added here). */
    public void header(int flags, double waterY, double eyeX, double eyeY, double eyeZ) {
        int f = flags & 0x00FF;
        if (!blockEmpty(FxShared.AMB_BASE, FxShared.AMB_SIZE)) {
            f |= FxShared.F_AMBIENCE;
        }
        if (!blockEmpty(FxShared.FISH_BASE, FxShared.FISH_SIZE)) {
            f |= FxShared.F_FISHING;
        }
        if (!blockEmpty(FxShared.SEA_BASE, FxShared.SEA_SIZE)) {
            f |= FxShared.F_SEA;
        }
        if (!blockEmpty(FxShared.STORY_BASE, FxShared.STORY_SIZE)) {
            f |= FxShared.F_STORY;
        }
        if (!blockEmpty(FxShared.HUD_BASE, FxShared.HUD_SIZE)) {
            f |= FxShared.F_HUD;
        }
        put(FxShared.FLAGS, f);
        put(FxShared.WATER_Y, FxShared.pos(waterY - oy));
        put(FxShared.EYE_X, FxShared.pos(eyeX - ox));
        put(FxShared.EYE_Y, FxShared.pos(eyeY - oy));
        put(FxShared.EYE_Z, FxShared.pos(eyeZ - oz));
        // Anything changed since the last header: a new update for the interpolation
        if (globalsVersion != sequencedVersion) {
            values[FxShared.SEQ] = (values[FxShared.SEQ] + 1) & 0xFFFF;
            globalsVersion++;
            sequencedVersion = globalsVersion;
        }
    }

    /** The viewer's graphics option bits ({@code FxShared.O_*}), sent with the header. */
    public void options(int mask) {
        put(FxShared.OPTIONS, mask & FxShared.O_ALL);
    }

    // ------------------------------------------------------------------ Domain blocks

    /** Sets a domain block slot. */
    public void set(int slot, int value) {
        checkBlock(slot, 1);
        positions.remove(slot);
        put(slot, value & 0xFFFF);
    }

    /** Sets slots slot..slot+2 to a world position. */
    public void setPos(int slot, double x, double y, double z) {
        checkBlock(slot, 3);
        double[] p = positions.computeIfAbsent(slot, ignored -> new double[3]);
        p[0] = x;
        p[1] = y;
        p[2] = z;
        encodePos(slot, p);
    }

    /** Zeroes a domain block. */
    public void clear(int base, int size) {
        checkBlock(base, size);
        for (int s = base; s < base + size; s++) {
            positions.remove(s);
            put(s, 0);
        }
    }

    public int get(int slot) {
        return values[slot];
    }

    // ------------------------------------------------------------------ Effects

    // The story shader picks the youngest fade. A held cover must never reappear
    // after its shorter reveal expires. Keep only one wipe, leaving flashes and other FX alone.
    private static boolean wipe(int packed) {
        return packed == FxShared.kind(FxShared.K_STORY_FIRST, 2)
                || packed == FxShared.kind(FxShared.K_STORY_FIRST, 3);
    }

    /**
     * Adds a timed effect; the oldest row makes room when the table is full.
     *
     * @param gameTime the world's game time now
     */
    public void effect(
            int kind,
            int style,
            double x,
            double y,
            double z,
            double size,
            double aux,
            double dirRadians,
            int ticks,
            int rgb,
            long gameTime) {
        int t = Math.clamp(ticks, 1, 0xFFFE);
        int packed = FxShared.kind(kind, style);
        if (wipe(packed)) {
            for (int i = 0; i < rows.length; i++) {
                Row old = rows[i];
                if (old != null && wipe(old.kind)) rows[i] = null;
            }
        }
        int slot = -1;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < rows.length; i++) {
            Row r = rows[i];
            if (r == null) {
                slot = i;
                break;
            }
            if (r.added < oldest) {
                oldest = r.added;
                slot = i;
            }
        }
        Row r = new Row();
        r.kind = packed;
        r.x = x;
        r.y = y;
        r.z = z;
        r.size = size;
        r.aux = aux;
        r.dir = dirRadians;
        r.start = FxShared.stamp(gameTime);
        r.ticks = t;
        r.color = FxShared.rgb565(rgb);
        r.until = gameTime + t;
        r.added = gameTime;
        rows[slot] = r;
        effectsVersion++;
    }

    /**
     * Drops rows whose time is up.
     *
     * @return true when the table changed
     */
    public boolean expire(long gameTime) {
        boolean changed = false;
        for (int i = 0; i < rows.length; i++) {
            Row r = rows[i];
            if (r != null && gameTime >= r.until) {
                rows[i] = null;
                changed = true;
            }
        }
        if (changed) {
            effectsVersion++;
        }
        return changed;
    }

    /**
     * Drops every effect row (world change: their positions and stamps belong to the old world).
     */
    public void clearEffects() {
        Arrays.fill(rows, null);
        effectsVersion++;
    }

    public int effectCount() {
        int n = 0;
        for (Row r : rows) {
            if (r != null) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ Output

    /** Whether there is anything to draw (a domain block or an effect). */
    public boolean active() {
        return effectCount() > 0
                || !blockEmpty(FxShared.AMB_BASE, FxShared.GLOBALS - FxShared.AMB_BASE)
                || !blockEmpty(FxShared.HUD_BASE, FxShared.HUD_SIZE);
    }

    /** Values of {@link #GLOBAL_SLOTS} (header, domain blocks, HUD), in that order. */
    public int[] globals() {
        int[] out = new int[GLOBAL_SLOTS.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = values[GLOBAL_SLOTS[i]];
        }
        return out;
    }

    /** Effect table (slots FX_BASE .. FX_END), encoded against the current origin. */
    public int[] effects() {
        int[] out = new int[FxShared.FX_STRIDE * FxShared.FX_MAX];
        for (int i = 0; i < rows.length; i++) {
            Row r = rows[i];
            if (r == null) {
                continue;
            }
            int b = i * FxShared.FX_STRIDE;
            out[b + FxShared.FX_KIND] = r.kind;
            out[b + FxShared.FX_X] = FxShared.pos(r.x - ox);
            out[b + FxShared.FX_Y] = FxShared.pos(r.y - oy);
            out[b + FxShared.FX_Z] = FxShared.pos(r.z - oz);
            out[b + FxShared.FX_SIZE] = FxShared.len(r.size);
            out[b + FxShared.FX_AUX] = FxShared.len(r.aux);
            out[b + FxShared.FX_DIR] = FxShared.angle(r.dir);
            out[b + FxShared.FX_START] = r.start;
            out[b + FxShared.FX_TICKS] = r.ticks;
            out[b + FxShared.FX_COLOR] = r.color;
        }
        return out;
    }

    /** Changes whenever {@link #globals()} changes. */
    public int globalsVersion() {
        return globalsVersion;
    }

    /** Changes whenever {@link #effects()} changes. */
    public int effectsVersion() {
        return effectsVersion;
    }

    // ------------------------------------------------------------------ Internals

    private void put(int slot, int value) {
        if (values[slot] != value) {
            values[slot] = value;
            globalsVersion++;
        }
    }

    private void setInt(int slot, int value) {
        put(slot, (value >>> 16) & 0xFFFF);
        put(slot + 1, value & 0xFFFF);
    }

    private void encodePos(int slot, double[] p) {
        put(slot, FxShared.pos(p[0] - ox));
        put(slot + 1, FxShared.pos(p[1] - oy));
        put(slot + 2, FxShared.pos(p[2] - oz));
    }

    private boolean blockEmpty(int base, int size) {
        for (int s = base; s < base + size; s++) {
            if (values[s] != 0) {
                return false;
            }
        }
        return true;
    }

    private static void checkBlock(int slot, int count) {
        boolean blocks = slot >= FxShared.AMB_BASE && slot + count <= FxShared.GLOBALS;
        boolean hud =
                slot >= FxShared.HUD_BASE && slot + count <= FxShared.HUD_BASE + FxShared.HUD_SIZE;
        if (!blocks && !hud) {
            throw new IllegalArgumentException(
                    "domain block slots "
                            + FxShared.AMB_BASE
                            + "~"
                            + (FxShared.GLOBALS - 1)
                            + " or HUD "
                            + FxShared.HUD_BASE
                            + "~"
                            + (FxShared.SLOTS - 1)
                            + ": "
                            + slot);
        }
    }
}
