#ifndef HARBOR_FX_SHARED_GLSL
#define HARBOR_FX_SHARED_GLSL
#include <harbor:fx_bus.glsl>
// Shared shader bus page (row 1 of the bus target). Slot numbers mirror Common fx/FxShared.java
// (checked by a test). Core FxService writes it; positions are relative to the page origin.

const int SH_OPACITY = 44;
const int SH_MAGIC_VALUE = 24229;
const int SH_NEVER = 65535;
const int SH_UNIT = 32;
const int SH_MAGIC = 0;
const int SH_ORIGIN_X = 1;
const int SH_ORIGIN_Y = 3;
const int SH_ORIGIN_Z = 5;
const int SH_FLAGS = 7;
const int SH_WATER_Y = 8;
const int SH_EYE_X = 9;
const int SH_EYE_Y = 10;
const int SH_EYE_Z = 11;
const int SH_F_INTENSITY_MASK = 3;
const int SH_F_UNDERWATER = 4;
// Local cache only. No change to the server's shared page layout.
const int META_AMB_WEATHER = 6;
const int SH_F_RAIN = 8;
const int SH_F_THUNDER = 16;
const int SH_F_AMBIENCE = 256;
const int SH_F_FISHING = 512;
const int SH_F_SEA = 1024;
const int SH_F_STORY = 2048;
const int SH_F_HUD = 4096;
const int SH_AMB_BASE = 12;
const int SH_AMB_SIZE = 10;
const int SH_FISH_BASE = 22;
const int SH_FISH_SIZE = 10;
const int SH_SEA_BASE = 32;
const int SH_SEA_SIZE = 8;
const int SH_STORY_BASE = 40;
const int SH_STORY_SIZE = 8;
const int SH_GLOBALS = 48;
const int SH_FX_BASE = 48;
const int SH_FX_STRIDE = 10;
const int SH_FX_MAX = 16;
const int SH_FX_KIND = 0;
const int SH_FX_X = 1;
const int SH_FX_Y = 2;
const int SH_FX_Z = 3;
const int SH_FX_SIZE = 4;
const int SH_FX_AUX = 5;
const int SH_FX_DIR = 6;
const int SH_FX_START = 7;
const int SH_FX_TICKS = 8;
const int SH_FX_COLOR = 9;
const int SH_FX_END = 208;
const int SH_HUD_BASE = 208;
const int SH_HUD_SIZE = 45;
const int SH_H_WIDGETS = 0;
const int SH_W_BOSS = 1;
const int SH_W_FISHING = 2;
const int SH_W_PLAYER = 4;
const int SH_W_COMBO = 8;
const int SH_W_CARD = 16;
const int SH_W_SHIP = 32;
const int SH_W_MAP = 64;
const int SH_W_MAP_SMALL = 128;
const int SH_W_MAP_LARGE = 256;
const int SH_W_MAP_TACKLE = 512;
const int SH_W_MAP_SHIPYARD = 1024;
const int SH_W_MAP_MASK = 1984;
const int SH_H_BOSS_HP = 1;
const int SH_H_BOSS_TRAIL = 2;
const int SH_H_BOSS_SHIELD = 3;
const int SH_H_BOSS_STATE = 4;
const int SH_H_BOSS_COLOR = 5;
const int SH_H_BOSS_HIT = 6;
const int SH_H_BOSS_HULL = 7;
const int SH_H_BOSS_HEAT = 8;
const int SH_H_FISH_TENSION = 10;
const int SH_H_FISH_SAFE_LO = 11;
const int SH_H_FISH_SAFE_HI = 12;
const int SH_H_FISH_PROGRESS = 13;
const int SH_H_FISH_STATE = 14;
const int SH_H_FISH_COLOR = 15;
const int SH_H_FISH_WARN = 16;
const int SH_H_FISH_DANGER = 17;
const int SH_H_PLAYER_HP = 18;
const int SH_H_PLAYER_HP_MAX = 19;
const int SH_H_PLAYER_GAUGE = 20;
const int SH_H_PLAYER_GAUGE_KIND = 21;
const int SH_H_PLAYER_HIT = 22;
const int SH_H_COMBO_COUNT = 24;
const int SH_H_COMBO_RANK = 25;
const int SH_H_COMBO_HIT = 26;
const int SH_H_COMBO_COLOR = 27;
const int SH_H_CARD_KIND = 28;
const int SH_H_CARD_VALUE = 29;
const int SH_H_CARD_GRADE = 30;
const int SH_H_CARD_COLOR = 31;
const int SH_H_CARD_START = 32;
const int SH_H_FREE = 33;
const int SH_H_SHIP_SPEED = 40;
const int SH_H_SHIP_HEADING = 41;
const int SH_H_SHIP_HULL = 42;
const int SH_H_SHIP_STATE = 43;
const int SH_H_SHIP_HIT = 44;
const int SH_SHIP_STORM = 1;
const int SH_SHIP_DRIVING = 2;
const int SH_SHIP_LOW = 4;
const int SH_SHIP_MAX_SHIFT = 8;
const int SH_SEQ = 253;
const int SH_OPTIONS = 254;
const int SH_SLOTS = 255;
const int SH_O_BLOOM = 1;
const int SH_O_SKY = 2;
const int SH_O_FOG = 4;
const int SH_O_WATER = 8;
const int SH_O_PARTICLES = 16;
const int SH_O_LIGHT_SHAFTS = 32;
const int SH_O_DISTORTION = 64;
const int SH_O_CAMERA = 128;
const int SH_O_IMPACT = 256;
const int SH_O_WEATHER = 512;
const int SH_O_FISHING = 1024;
const int SH_O_BOSS = 2048;
const int SH_O_STORY = 4096;
const int SH_O_HUD = 8192;
const int SH_O_ALL = 16383;
const int SH_STALE = 255;
const int SH_K_RIPPLE = 1;
const int SH_K_PILLAR = 2;
const int SH_PILLAR_RISE = 1;
const int SH_K_GLOW = 3;
const int SH_K_SHOCK = 4;
const int SH_K_SPARK = 5;
const int SH_K_SHADOW = 6;
const int SH_K_ARC = 7;
const int SH_K_STREAKS = 8;
const int SH_K_DOME = 9;
const int SH_K_IMPACT = 10;
const int SH_K_CATCH_SKIN = 11;
const int SH_CS_AURORA = 0;
const int SH_CS_SAKURA = 1;
const int SH_CS_STARFALL = 2;
const int SH_CS_FLAME = 3;
const int SH_CS_THUNDER = 4;
const int SH_CS_TIDE = 5;
const int SH_CS_HEARTS = 6;
const int SH_CS_GALAXY = 7;
const int SH_K_CAST_SKIN = 12;
const int SH_K_WAKE = 13;
const int SH_CT_LOTUS = 0;
const int SH_CT_RUNE = 1;
const int SH_CT_STAR = 2;
const int SH_CT_HEART = 3;
const int SH_CT_NEON = 4;
const int SH_CT_FROST = 5;
const int SH_CARD_SKIN_SHIFT = 9;
const int SH_CARD_SKIN_MASK = 15;
const int SH_CD_GOLD = 1;
const int SH_CD_RAINBOW = 2;
const int SH_CD_NEON = 3;
const int SH_CD_FIRE = 4;
const int SH_CD_ICE = 5;
const int SH_CD_GALAXY = 6;
const int SH_K_FISHING_FIRST = 16;
const int SH_K_FISHING_LAST = 31;
const int SH_K_AMBIENCE_FIRST = 32;
const int SH_K_AMBIENCE_LAST = 47;
const int SH_K_SEA_FIRST = 48;
const int SH_K_SEA_LAST = 63;
const int SH_K_STORY_FIRST = 64;
const int SH_K_STORY_LAST = 79;

int shRaw(sampler2D b, int slot) {
    vec3 c = texelFetch(b, ivec2(slot, 1), 0).rgb;
    ivec3 q = ivec3(c * 255.0 + 0.5);
    return (q.r << 16) | (q.g << 8) | q.b;
}

int shU(sampler2D b, int slot) {
    return shRaw(b, slot) & 65535;
}

int shS(sampler2D b, int slot) {
    int v = shU(b, slot);
    return v >= 32768 ? v - 65536 : v;
}

/** Position slot (blocks). Header and block slots glide between server updates (fx_cache rows). */
float shPos(sampler2D b, int slot) {
    float cur = float(shS(b, slot)) / float(SH_UNIT);
    if (slot >= SH_GLOBALS) return cur;
    float prev = float(busRowS(b, slot, ROW_SHARED_PREV)) / float(SH_UNIT);
    float a = texelFetch(b, ivec2(META_SHARED_ALPHA, ROW_META), 0).r;
    return mix(prev, cur, a);
}

vec3 shPos3(sampler2D b, int slot) {
    return vec3(shPos(b, slot), shPos(b, slot + 1), shPos(b, slot + 2));
}

float shLen(sampler2D b, int slot) {
    return float(shU(b, slot)) / float(SH_UNIT);
}

float shRatio(sampler2D b, int slot) {
    return float(shU(b, slot)) / 65535.0;
}

int shInt(sampler2D b, int slot) {
    return (shU(b, slot) << 16) | shU(b, slot + 1);
}

bool shLive(sampler2D b) {
    return shRaw(b, SH_MAGIC) == SH_MAGIC_VALUE;
}

ivec3 shOrigin(sampler2D b) {
    return ivec3(shInt(b, SH_ORIGIN_X), shInt(b, SH_ORIGIN_Y), shInt(b, SH_ORIGIN_Z));
}

/** Frames since the shared page was last seen on screen (written by fx_cache). */
float shStale(sampler2D b) {
    return texelFetch(b, ivec2(SH_STALE, 1), 0).r * 255.0;
}

/** Stamp age of a shared slot (ticks; never → huge). */
float shAge(sampler2D b, int slot, float now) {
    return ageOf(now, shU(b, slot));
}

bool shHas(sampler2D b, int flag) {
    return (shU(b, SH_FLAGS) & flag) != 0;
}

/** The viewer's graphics options (SH_O_* bits, /설정); everything on without a shared page. */
int shOptions(sampler2D b) {
    return shLive(b) ? shU(b, SH_OPTIONS) : SH_O_ALL;
}
#endif
