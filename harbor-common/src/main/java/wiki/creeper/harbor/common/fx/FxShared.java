package wiki.creeper.harbor.common.fx;

import java.util.List;

/**
 * Slot table of the shared shader bus page (resource pack post effect {@code harbor:fx}, Core
 * FxService, proposed). Uses no server API.
 *
 * <p>The pack's {@code core/text.vsh} turns glyphs of a text display at the viewer's eyes into
 * pixels on the top screen edge: text opacity {@link #OPACITY} glyphs land on the second bus row
 * (opacity 43 is the boss page, Harbor-Boss FxBus). A glyph's color is {@code slot << 16 | value};
 * every slot holds one 16-bit value. The post effect reads the row back and draws scene blocks
 * (ambience, fishing, sea event, story) and the effect table in the real world.
 *
 * <p>The slot numbers are mirrored in {@code harbor:fx_shared.glsl} (checked by a test). Positions
 * are relative to the viewer's origin ({@link #ORIGIN_X}..), which Core re-anchors near the viewer.
 */
public final class FxShared {

    /** Text opacity marking shared bus glyphs. */
    public static final int OPACITY = 0x2C;

    /**
     * Persistent data key (namespace harbor) holding a bus display's owner UUID. Core stops every
     * other player from tracking such a display: another viewer's glyphs on screen overwrite the
     * viewer's own bus pixels and the shader switches on and off (proposed).
     */
    public static final String OWNER_KEY = "fx_owner";

    /** Value of {@link #MAGIC}: the shader ignores the page without it. */
    public static final int MAGIC_VALUE = 0x5EA5;

    /** Stamp meaning "never happened". */
    public static final int NEVER = 0xFFFF;

    /** Positions are sent in 1/32 block relative to the origin (±1024 blocks). */
    public static final int UNIT = 32;

    // ------------------------------------------------------------------ Header

    public static final int MAGIC = 0;

    /** Origin block X (int32 as hi, lo). */
    public static final int ORIGIN_X = 1;

    public static final int ORIGIN_Y = 3;
    public static final int ORIGIN_Z = 5;
    public static final int FLAGS = 7;

    /** Water surface height near the viewer, relative to the origin (1/32 block). */
    public static final int WATER_Y = 8;

    /** Viewer eye position relative to the origin (1/32 block), for effects that follow them. */
    public static final int EYE_X = 9;

    public static final int EYE_Y = 10;
    public static final int EYE_Z = 11;

    /** Flag bits: presentation intensity (0 minimal … 2 full) in bits 0-1. */
    public static final int F_INTENSITY_MASK = 3;

    /** Camera (eye) is under water. */
    public static final int F_UNDERWATER = 1 << 2;

    /** It is raining where the viewer is. */
    public static final int F_RAIN = 1 << 3;

    /** Thunderstorm. */
    public static final int F_THUNDER = 1 << 4;

    /** The block of that domain holds data (set by Core when a block is not empty). */
    public static final int F_AMBIENCE = 1 << 8;

    public static final int F_FISHING = 1 << 9;
    public static final int F_SEA = 1 << 10;
    public static final int F_STORY = 1 << 11;
    public static final int F_HUD = 1 << 12;

    // ------------------------------------------------------------------ Domain blocks

    /** Region ambience (Harbor-World). */
    public static final int AMB_BASE = 12;

    public static final int AMB_SIZE = 10;

    /** Fishing session (Harbor-Fishing). */
    public static final int FISH_BASE = 22;

    public static final int FISH_SIZE = 10;

    /** Sea event (Harbor-World). */
    public static final int SEA_BASE = 32;

    public static final int SEA_SIZE = 8;

    /** Story moments (lighthouse, cutscenes). */
    public static final int STORY_BASE = 40;

    public static final int STORY_SIZE = 8;

    /** Header + blocks (they share one display). */
    public static final int GLOBALS = 48;

    // ------------------------------------------------------------------ Effect table

    public static final int FX_BASE = 48;
    public static final int FX_STRIDE = 10;
    public static final int FX_MAX = 16;

    /** Kind (low byte) and style (high byte). */
    public static final int FX_KIND = 0;

    public static final int FX_X = 1;
    public static final int FX_Y = 2;
    public static final int FX_Z = 3;

    /** Radius (1/32 block). */
    public static final int FX_SIZE = 4;

    /** Kind specific: height, inner radius, length (1/32 block) or a ratio. */
    public static final int FX_AUX = 5;

    /** Direction (0..65535 = 0..2π, 0 = +Z, toward +X). */
    public static final int FX_DIR = 6;

    public static final int FX_START = 7;
    public static final int FX_TICKS = 8;

    /** RGB565. */
    public static final int FX_COLOR = 9;

    /** Highest effect slot + 1. */
    public static final int FX_END = FX_BASE + FX_STRIDE * FX_MAX;

    // ------------------------------------------------------------------ HUD block

    /**
     * Screen HUD (boss bar, player bars, gauges, combo, result cards: drawn by the overlay pass in
     * place of vanilla looking UI). Sent with the header (it changes often).
     */
    public static final int HUD_BASE = 208;

    public static final int HUD_SIZE = 45;

    /** HUD widget bits (slot HUD_BASE + H_WIDGETS): which widgets are shown. */
    public static final int H_WIDGETS = 0;

    public static final int W_BOSS = 1;
    public static final int W_FISHING = 1 << 1;
    public static final int W_PLAYER = 1 << 2;
    public static final int W_COMBO = 1 << 3;
    public static final int W_CARD = 1 << 4;

    /** Sailing gauge (Harbor-World ships, proposed): speed, compass and hull. */
    public static final int W_SHIP = 1 << 5;

    /** Coastal minimap, scale and destination share the widget mask. */
    public static final int W_MAP = 1 << 6;

    public static final int W_MAP_SMALL = 1 << 7;
    public static final int W_MAP_LARGE = 1 << 8;
    public static final int W_MAP_TACKLE = 1 << 9;
    public static final int W_MAP_SHIPYARD = 1 << 10;
    public static final int W_MAP_MASK =
            W_MAP | W_MAP_SMALL | W_MAP_LARGE | W_MAP_TACKLE | W_MAP_SHIPYARD;

    /** Boss bar (Harbor-Boss): HP ratio, HP a moment ago (damage trail), shield ratio. */
    public static final int H_BOSS_HP = 1;

    public static final int H_BOSS_TRAIL = 2;
    public static final int H_BOSS_SHIELD = 3;

    /** Segments (bits 0-7), phase (8-11), enraged (12), weak point open (13). */
    public static final int H_BOSS_STATE = 4;

    /** RGB565 theme color, and the stamp of the last hit (flash). */
    public static final int H_BOSS_COLOR = 5;

    public static final int H_BOSS_HIT = 6;

    /** Ship hull ratio (boss fights at sea) and the final tug heat. */
    public static final int H_BOSS_HULL = 7;

    public static final int H_BOSS_HEAT = 8;

    /** Fishing gauge (Harbor-Fishing): tension, safe zone low/high, fish progress (0..1). */
    public static final int H_FISH_TENSION = 10;

    public static final int H_FISH_SAFE_LO = 11;
    public static final int H_FISH_SAFE_HI = 12;
    public static final int H_FISH_PROGRESS = 13;

    /** Reeling (bit 0), fish pattern (bits 4-7), grade (bits 8-11). */
    public static final int H_FISH_STATE = 14;

    /** RGB565 grade color, and the stamp of the last warning (line about to snap). */
    public static final int H_FISH_COLOR = 15;

    public static final int H_FISH_WARN = 16;

    /** Tension ratio where the gauge's danger zone starts (balance warn_tension). */
    public static final int H_FISH_DANGER = 17;

    /** Player bars: health ratio, max health (half hearts), secondary gauge ratio, its kind. */
    public static final int H_PLAYER_HP = 18;

    public static final int H_PLAYER_HP_MAX = 19;
    public static final int H_PLAYER_GAUGE = 20;

    /** 0 none, 1 oxygen, 2 cold, 3 heat, 4 stamina. */
    public static final int H_PLAYER_GAUGE_KIND = 21;

    /** Stamp of the last damage taken (bar flash). */
    public static final int H_PLAYER_HIT = 22;

    /** Combo / rank: count, rank (0 none, 1 D … 5 S, 6 SS), stamp of the last hit, RGB565. */
    public static final int H_COMBO_COUNT = 24;

    public static final int H_COMBO_RANK = 25;
    public static final int H_COMBO_HIT = 26;
    public static final int H_COMBO_COLOR = 27;

    /** Result card (catch, record, boss clear): kind, main number, grade/stars, RGB565, stamp. */
    public static final int H_CARD_KIND = 28;

    public static final int H_CARD_VALUE = 29;
    public static final int H_CARD_GRADE = 30;
    public static final int H_CARD_COLOR = 31;
    public static final int H_CARD_START = 32;

    /** Free for the HUD owner: HUD_BASE + 33 .. 39. */
    public static final int H_FREE = 33;

    /**
     * Sailing gauge (Harbor-World, proposed): speed in 1/100 knot, heading ({@link #angle}: 0 = +Z,
     * toward +X), hull ratio, state bits (SHIP_*), and the stamp of the last hull hit.
     */
    public static final int H_SHIP_SPEED = 40;

    public static final int H_SHIP_HEADING = 41;
    public static final int H_SHIP_HULL = 42;
    public static final int H_SHIP_STATE = 43;
    public static final int H_SHIP_HIT = 44;

    /** H_SHIP_STATE: in a storm, boost (forward held), wrecked soon (hull under 25%). */
    public static final int SHIP_STORM = 1;

    public static final int SHIP_DRIVING = 1 << 1;
    public static final int SHIP_LOW = 1 << 2;

    /** H_SHIP_STATE bits 8-15: top speed of the ship in knots (the gauge's full scale). */
    public static final int SHIP_MAX_SHIFT = 8;

    /**
     * Update sequence: bumped whenever the header, blocks or HUD change. The cache pass keeps the
     * previous values of a page and interpolates positions between updates (server ticks come at 20
     * Hz, frames much faster), so moving effects glide instead of jumping every tick.
     */
    public static final int SEQ = HUD_BASE + HUD_SIZE;

    /**
     * Graphics options of the viewer (/설정, Core FxOption): bit mask of {@link #O_BLOOM}.. Shader
     * parts whose bit is off are skipped (absent page = everything on).
     */
    public static final int OPTIONS = SEQ + 1;

    /** Highest slot + 1. */
    public static final int SLOTS = OPTIONS + 1;

    // ------------------------------------------------------------------ Graphics option bits

    /** Bloom (glow spread); off = the lite post effect without the blur passes. */
    public static final int O_BLOOM = 1;

    /** Painted sky and clouds. */
    public static final int O_SKY = 1 << 1;

    /** Distance fog, low mist and the color grade. */
    public static final int O_FOG = 1 << 2;

    /** Water reflections, glints, foam and caustics. */
    public static final int O_WATER = 1 << 3;

    /** Region particles (spores, snow, embers, plankton motes). */
    public static final int O_PARTICLES = 1 << 4;

    /** Light shafts (sun rays, boss aura rays, lens flare). */
    public static final int O_LIGHT_SHAFTS = 1 << 5;

    /** Screen wobble and refraction (heat haze, underwater, shock rings). */
    public static final int O_DISTORTION = 1 << 6;

    /** Camera effects: shake, chromatic aberration, pulses and flashes. */
    public static final int O_CAMERA = 1 << 7;

    /** Impact frames. */
    public static final int O_IMPACT = 1 << 8;

    /** Sea event presentation (storm, ghost ship, migration). */
    public static final int O_WEATHER = 1 << 9;

    public static final int O_FISHING = 1 << 10;
    public static final int O_BOSS = 1 << 11;
    public static final int O_STORY = 1 << 12;
    public static final int O_HUD = 1 << 13;

    /** Every option on. */
    public static final int O_ALL = (1 << 14) - 1;

    /** Stale frame counter (written by the cache pass, past the slots). */
    public static final int STALE = 255;

    // ------------------------------------------------------------------ Generic kinds (1..15)

    /** Expanding rings on the water surface. aux = ring count (1..4). */
    public static final int K_RIPPLE = 1;

    /** Vertical light beam. aux = height (1/32 block). */
    public static final int K_PILLAR = 2;

    /** Style of K_PILLAR: the beam shoots up from the ground instead of standing at full height. */
    public static final int PILLAR_RISE = 1;

    /** Soft point light lighting the ground around it. */
    public static final int K_GLOW = 3;

    /** Expanding shock ring on the ground with refraction. */
    public static final int K_SHOCK = 4;

    /** Burst of sparkles rising from the point. */
    public static final int K_SPARK = 5;

    /** Dark silhouette under the water surface, facing dir. aux = length (1/32 block). */
    public static final int K_SHADOW = 6;

    /** Crescent slash arc sweeping around the point (anime style). aux = arc angle (degrees). */
    public static final int K_ARC = 7;

    /** Burst of long light streaks shooting out of the point. aux = streak count. */
    public static final int K_STREAKS = 8;

    /** Translucent energy dome with sweeping arcs. */
    public static final int K_DOME = 9;

    /**
     * Impact frame: the screen freezes into a high contrast monochrome with radial speed lines
     * centered on the point (big moments only, a few ticks).
     */
    public static final int K_IMPACT = 10;

    /**
     * Catch effect cosmetic (Harbor-Shop catch_fx with a shader skin, proposed): style = skin
     * ({@code CS_*}), size = radius, aux = height, color = accent.
     */
    public static final int K_CATCH_SKIN = 11;

    // Catch effect skins (style of K_CATCH_SKIN), named by CATCH_SKINS
    public static final int CS_AURORA = 0;

    public static final int CS_SAKURA = 1;

    public static final int CS_STARFALL = 2;

    public static final int CS_FLAME = 3;

    public static final int CS_THUNDER = 4;

    public static final int CS_TIDE = 5;

    public static final int CS_HEARTS = 6;

    public static final int CS_GALAXY = 7;

    /** Skin names in style order (shop/catch_fx.yml shader, /harbor catchfx). */
    public static final List<String> CATCH_SKINS =
            List.of("aurora", "sakura", "starfall", "flame", "thunder", "tide", "hearts", "galaxy");

    /** Style of a skin name, -1 when unknown. */
    public static int catchSkin(String name) {
        return CATCH_SKINS.indexOf(name);
    }

    /**
     * Bobber landing cosmetic (Harbor-Shop line_fx with a shader skin, proposed): a flat figure on
     * the water at the bobber, style = skin ({@code CT_*}), size = radius.
     */
    public static final int K_CAST_SKIN = 12;

    // Bobber landing skins (style of K_CAST_SKIN), named by CAST_SKINS
    public static final int CT_LOTUS = 0;
    public static final int CT_RUNE = 1;
    public static final int CT_STAR = 2;
    public static final int CT_HEART = 3;
    public static final int CT_NEON = 4;
    public static final int CT_FROST = 5;

    /** Landing skin names in style order (cosmetics.yml line_fx shader, /harbor catchfx). */
    public static final List<String> CAST_SKINS =
            List.of("lotus", "rune", "star", "heart", "neon", "frost");

    /** Style of a landing skin name, -1 when unknown. */
    public static int castSkin(String name) {
        return CAST_SKINS.indexOf(name);
    }

    /**
     * Result card number skin (Harbor-Shop card_fx, proposed): bits of H_CARD_GRADE of a fishing
     * card from this shift ({@code CD_*}, 0 = the plain digits).
     */
    public static final int CARD_SKIN_SHIFT = 9;

    public static final int CARD_SKIN_MASK = 15;
    public static final int CD_GOLD = 1;
    public static final int CD_RAINBOW = 2;
    public static final int CD_NEON = 3;
    public static final int CD_FIRE = 4;
    public static final int CD_ICE = 5;
    public static final int CD_GALAXY = 6;

    /** Number skin names in style order from 1 (cosmetics.yml card_fx shader, /harbor catchfx). */
    public static final List<String> CARD_SKINS =
            List.of("gold", "rainbow", "neon", "fire", "ice", "galaxy");

    /** Style (1..) of a number skin name, -1 when unknown. */
    public static int cardSkin(String name) {
        int i = CARD_SKINS.indexOf(name);
        return i < 0 ? -1 : i + 1;
    }

    /**
     * Ship wake segment (Harbor-World, proposed): flat foam on the water from the stern point p
     * along dir, growing to aux blocks over style ticks (the emit period) while the ship sails on,
     * then opening into a V (Kelvin arms) and fading over the row's ticks. size = half beam. The
     * newest segment also draws the bow wave and hull side wash. Segments chain end to end.
     */
    public static final int K_WAKE = 13;

    /** Kinds each domain may define in its own include (inclusive ranges). */
    public static final int K_FISHING_FIRST = 16;

    public static final int K_FISHING_LAST = 31;
    public static final int K_AMBIENCE_FIRST = 32;
    public static final int K_AMBIENCE_LAST = 47;
    public static final int K_SEA_FIRST = 48;
    public static final int K_SEA_LAST = 63;
    public static final int K_STORY_FIRST = 64;
    public static final int K_STORY_LAST = 79;

    private FxShared() {}

    // ------------------------------------------------------------------ Encoding helpers

    /** Signed position in {@link #UNIT}ths, clamped to int16. */
    public static int pos(double blocks) {
        long v = Math.round(blocks * UNIT);
        return Math.clamp(v, Short.MIN_VALUE, Short.MAX_VALUE) & 0xFFFF;
    }

    /** Unsigned length in {@link #UNIT}ths. */
    public static int len(double blocks) {
        long v = Math.round(blocks * UNIT);
        return Math.clamp(v, 0, 0xFFFF);
    }

    /** 0..1 as 0..65535. */
    public static int ratio(double r) {
        return (int) Math.round(Math.clamp(r, 0.0, 1.0) * 0xFFFF);
    }

    /** Angle (radians, any range) as 0..65535. */
    public static int angle(double radians) {
        double turns = radians / (Math.PI * 2);
        turns -= Math.floor(turns);
        return (int) Math.round(turns * 65536) & 0xFFFF;
    }

    /** RGB888 → RGB565. */
    public static int rgb565(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3);
    }

    /**
     * Stamp of a world game time: the shader compares it with {@code GameTime} (client game time
     * mod 24000 with the partial tick).
     */
    public static int stamp(long gameTime) {
        return (int) Math.floorMod(gameTime, 24000L);
    }

    /** Glyph color carrying a slot value. */
    public static int glyph(int slot, int value) {
        if (slot < 0 || slot > 255) {
            throw new IllegalArgumentException("slot 0~255: " + slot);
        }
        return (slot << 16) | (value & 0xFFFF);
    }

    /** Kind slot value: kind in the low byte, style in the high byte. */
    public static int kind(int kind, int style) {
        return ((style & 0xFF) << 8) | (kind & 0xFF);
    }

    /** First slot of effect i. */
    public static int fx(int index) {
        if (index < 0 || index >= FX_MAX) {
            throw new IllegalArgumentException("effect 0~" + (FX_MAX - 1) + ": " + index);
        }
        return FX_BASE + index * FX_STRIDE;
    }
}
