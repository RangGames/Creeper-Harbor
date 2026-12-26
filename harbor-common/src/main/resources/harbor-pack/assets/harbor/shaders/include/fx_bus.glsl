#ifndef HARBOR_FX_BUS_GLSL
#define HARBOR_FX_BUS_GLSL
// Harbor boss shader bus (row 0 of the bus target). Slot numbers mirror Harbor-Boss
// logic/FxBus.java (checked by a test). The bus target is BUS_WIDTH x BUS_ROWS: texel (slot, 0) = boss
// page, (slot, 1) = shared page (fx_shared.glsl), rows 2..4 = previous values and meta (below);
// rgb = slot << 16 | value (exports: 24 bits).

const int BUS_WIDTH = 256;

// Keep all slots in narrow windows. Match the text vertex shader.
int busStride(ivec2 size) {
    if (size.x < BUS_WIDTH || size.y < 5) return 0;
    return size.x < BUS_WIDTH * 2 ? 1 : 2;
}
const int MAGIC_VALUE = 45301;
const int NEVER = 65535;
const float UNIT = 32.0;

const int SL_MAGIC = 0;
const int SL_ORIGIN_X = 1;
const int SL_ORIGIN_Y = 3;
const int SL_ORIGIN_Z = 5;
const int SL_BOSS_X = 7;
const int SL_BOSS_Y = 8;
const int SL_BOSS_Z = 9;
const int SL_BOSS_SIZE = 10;
const int SL_FLAGS = 11;
const int SL_HP = 12;
const int SL_HEAT = 13;
const int SL_HULL = 14;
const int SL_ST_HIT = 15;
const int SL_ST_MUD = 16;
const int SL_ST_SHAKE = 17;
const int SL_SHAKE = 18;
const int SL_ST_PHASE = 19;
const int SL_ST_WEAK = 20;
const int SL_COLOR_A = 21;
const int SL_COLOR_B = 22;
const int SL_BOSS_YAW = 23;
const int SL_ST_ROAR = 24;
const int SL_WATER_Y = 25;
const int SL_ARENA_R = 26;
const int SL_ST_BOSS_HIT = 27;
const int SL_ST_WEAK_HIT = 28;
const int SL_COLOR_WARN = 29;
const int SL_GRADE = 30;
const int SL_SEQ = 31;
const int GLOBALS = 32;

// Rows of the bus target besides the live pages (written by fx_cache): the previous values of each
// page and a meta row (arrival times, interpolation factors), so positions glide between server
// updates instead of jumping at 20 Hz.
const int ROW_BOSS_PREV = 2;
const int ROW_SHARED_PREV = 3;
const int ROW_META = 4;
const int BUS_ROWS = 5;
// Meta row texels: arrival time of the current / previous update (24-bit ticks * 256, mod a day),
// then the interpolation factor of each page (r channel 0..1)
const int META_BOSS_CUR = 0;
const int META_BOSS_PREV = 1;
const int META_SHARED_CUR = 2;
const int META_SHARED_PREV = 3;
const int META_BOSS_ALPHA = 4;
const int META_SHARED_ALPHA = 5;

const int F_FIGHT = 1;
const int F_WEAK = 2;
const int F_TUG = 4;
const int F_ENRAGED = 8;
const int F_MIST = 16;
const int F_AURA = 32;
const int F_HOOK = 64;
const int F_INTENSITY_SHIFT = 8;

const int FX_BASE = 32;
const int FX_STRIDE = 10;
const int FX_MAX = 8;
const int FX_KIND = 0;
const int FX_X = 1;
const int FX_Z = 2;
const int FX_Y = 3;
const int FX_SIZE = 4;
const int FX_AUX = 5;
const int FX_DIR = 6;
const int FX_START = 7;
const int FX_TICKS = 8;
const int FX_COLOR = 9;

const int K_CIRCLE = 1;
const int K_RING = 2;
const int K_LINE = 3;
const int K_CONE = 4;
const int K_IMPACT = 8;

const int T_DANGER = 0;
const int T_MUD = 1;
const int T_WATER = 2;
const int T_SLASH = 3;
const int T_STORM = 4;
const int T_FROST = 5;
const int T_INK = 6;
const int T_LAVA = 7;
const int T_VOID = 8;

const int I_SHOCK = 1;
const int I_MUD = 2;
const int I_WAVE = 3;
const int I_SLASH = 4;
const int I_BOLT = 5;
const int I_SHATTER = 6;
const int I_INK = 7;
const int I_ERUPT = 8;
const int I_NEBULA = 9;
const int I_SURGE = 10;

// Harpoon hit points and stagger (HitFeedback, proposed): two hit points written in turn
const int IMPACT_BASE = 112;
const int IMPACT_STRIDE = 6;
const int IMPACT_MAX = 2;
const int IM_X = 0;
const int IM_Y = 1;
const int IM_Z = 2;
const int IM_START = 3;
const int IM_KIND = 4;
const int IM_DIR = 5;
const int HIT_NORMAL = 1;
const int HIT_WEAK = 2;
const int HIT_ARMOR = 3;
const int HIT_BIG = 4;
const int SL_ST_STAGGER = 124;
const int SHARED_END = 125;
// Per viewer: their combo reached a new rank (stamp) and that rank
const int SL_ST_COMBO = 125;
const int SL_COMBO_TIER = 126;
const int EFFECTS_END = 127;

// Per viewer prompt in place of a subtitle (Harbor-Boss BossPrompts, proposed)
const int PROMPT_BASE = 160;
const int PR_KIND = 160;
const int PR_START = 161;
const int PR_TICKS = 162;
const int PR_KEYS = 163;
const int PR_STATE = 164;
const int PR_JUDGED = 165;
const int PROMPT_END = 166;
const int P_NONE = 0;
const int P_QTE = 1;
const int P_DODGE = 2;
const int P_PULL = 3;
const int P_WARN = 4;
const int P_WEAK = 5;
const int P_SNAG = 6;
const int P_FALL = 7;

const int EXPORT_BASE = 128;
const int EXPORT_COUNT = 22;
/** Frames since the bus was last seen on screen (written by fx_cache, r channel). */
const int SL_STALE = 159;

int busRaw(sampler2D b, int slot) {
    vec3 c = texelFetch(b, ivec2(slot, 0), 0).rgb;
    ivec3 q = ivec3(c * 255.0 + 0.5);
    return (q.r << 16) | (q.g << 8) | q.b;
}

int busU(sampler2D b, int slot) {
    return busRaw(b, slot) & 65535;
}

int busS(sampler2D b, int slot) {
    int v = busU(b, slot);
    return v >= 32768 ? v - 65536 : v;
}

int busRowS(sampler2D b, int slot, int row) {
    vec3 c = texelFetch(b, ivec2(slot, row), 0).rgb;
    ivec3 q = ivec3(c * 255.0 + 0.5);
    int v = ((q.r << 16) | (q.g << 8) | q.b) & 65535;
    return v >= 32768 ? v - 65536 : v;
}

/** Position slot (blocks). Global slots glide between the previous and current server update. */
float busPos(sampler2D b, int slot) {
    float cur = float(busS(b, slot)) / UNIT;
    if (slot >= GLOBALS) return cur;
    float prev = float(busRowS(b, slot, ROW_BOSS_PREV)) / UNIT;
    float a = texelFetch(b, ivec2(META_BOSS_ALPHA, ROW_META), 0).r;
    return mix(prev, cur, a);
}

float busLen(sampler2D b, int slot) {
    return float(busU(b, slot)) / UNIT;
}

float busRatio(sampler2D b, int slot) {
    return float(busU(b, slot)) / 65535.0;
}

int busInt(sampler2D b, int slot) {
    return (busU(b, slot) << 16) | busU(b, slot + 1);
}

float busF24(sampler2D b, int slot, float range) {
    return (float(busRaw(b, slot)) / 16777216.0 * 2.0 - 1.0) * range;
}

int busI24(sampler2D b, int slot) {
    return busRaw(b, slot) - 8388608;
}

bool busLive(sampler2D b) {
    // A cached boss page must release bloom and camera effects at the end of its fade.
    return busRaw(b, SL_MAGIC) == MAGIC_VALUE && texelFetch(b, ivec2(SL_STALE, 0), 0).r * 255.0 < 60.0;
}

mat4 busVP(sampler2D b) {
    mat4 m;
    for (int e = 0; e < 16; e++) m[e / 4][e % 4] = busF24(b, EXPORT_BASE + e, 16.0);
    return m;
}

ivec3 busCamBlock(sampler2D b) {
    return ivec3(busI24(b, EXPORT_BASE + 16), busI24(b, EXPORT_BASE + 17), busI24(b, EXPORT_BASE + 18));
}

vec3 busCamOffset(sampler2D b) {
    return vec3(busF24(b, EXPORT_BASE + 19, 8.0), busF24(b, EXPORT_BASE + 20, 8.0), busF24(b, EXPORT_BASE + 21, 8.0));
}

ivec3 busOrigin(sampler2D b) {
    return ivec3(busInt(b, SL_ORIGIN_X), busInt(b, SL_ORIGIN_Y), busInt(b, SL_ORIGIN_Z));
}

vec3 rgb565(int v) {
    return vec3(float((v >> 11) & 31) / 31.0, float((v >> 5) & 63) / 63.0, float(v & 31) / 31.0);
}

/** Ticks since a stamp (client game time vs server stamp, both mod 24000). Never → huge. */
float ageOf(float now, int stamp) {
    if (stamp == NEVER) return 1.0e6;
    float a = mod(now - float(stamp) + 24000.0, 24000.0);
    // A stamp slightly "in the future" (clock skew) counts as just now
    return a > 23000.0 ? 0.0 : a;
}

/** Stamp age of a bus slot. */
float busAge(sampler2D b, int slot, float now) {
    return ageOf(now, busU(b, slot));
}
#endif
