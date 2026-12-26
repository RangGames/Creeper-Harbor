#ifndef HARBOR_FX_HUD_KIT_GLSL
#define HARBOR_FX_HUD_KIT_GLSL
#include <harbor:fx_common.glsl>

// Shared bits of the shader HUD (harbor:fx_hud.glsl): the HUD context, vector shapes (the fishing
// pattern arrows), easing, number digits, the label tables and rank colors. The widgets are pixel
// art (fx_hud_pixel.glsl). No sampler here: every sampler a post shader declares must be bound by its
// pass, and only the overlay pass binds the UI atlas. The glyph order and the old distance field
// atlas constants (harbor-tools HudAtlas, fx_hud.png) stay for the label tables and their tests.
//
// HUD space: x = 0 .. aspect (left to right), y = 0 .. 1 (top to bottom), in screen heights.

// Glyph order and the old atlas layout (mirror harbor-tools HudAtlas, checked by a test)
const int HUD_ATLAS_COLS = 16;
const int HUD_ATLAS_ROWS = 4;
const float HUD_RANGE = 0.18;
const float HUD_BOX_Y0 = 0.14;
const float HUD_BOX_H = 0.72;
const int HUD_G_PERCENT = 10;
const int HUD_G_TIMES = 11;
const int HUD_G_SLASH = 12;
const int HUD_G_COLON = 13;
const int HUD_G_DOT = 14;
const int HUD_G_PLUS = 15;
const int HUD_G_MINUS = 16;
const int HUD_G_BANG = 17;
const int HUD_G_A = 18;

// Labels (the fishing hint uses extra UI glyphs 44-49 in the order 웅크리기줄감)
const int HUD_L_COMBO = 0;
const int HUD_L_HULL = 1;
const int HUD_L_HEAT = 2;
const int HUD_L_HOOK = 3;
const int HUD_L_ENRAGED = 4;
const int HUD_L_WEAK_POINT = 5;
const int HUD_L_TENSION = 6;
const int HUD_L_CATCH = 7;
const int HUD_L_NEW_RECORD = 8;
const int HUD_L_BOSS_CLEAR = 9;
const int HUD_L_RESULT = 10;
const int HUD_L_FAILED = 11;
const int HUD_L_HP = 12;
const int HUD_L_O2 = 13;
const int HUD_L_COLD = 14;
const int HUD_L_STAMINA = 15;
const int HUD_L_TUG = 16;
const int HUD_L_NEW = 17;
const int HUD_L_RANK = 18;
const int HUD_L_DMG = 19;
const int HUD_L_PHASE = 20;
const int HUD_L_REEL = 21;
const int HUD_L_TIME = 22;
const int HUD_L_CALM = 23;
const int HUD_L_CROUCH = 24;
const int HUD_L_REEL_IN = 25;
const int HUD_L_CM = 26;
const int HUD_L_KN = 27;
const int HUD_LABEL_CODES[135] = int[135](20, 32, 30, 19, 32, 25, 38, 29, 29, 25, 22, 18, 37, 25, 32, 32, 28, 22, 31, 35, 18, 24, 22, 21, 40, 22, 18, 28, -1, 33, 32, 26, 31, 37, 37, 22, 31, 36, 26, 32, 31, 20, 18, 37, 20, 25, 31, 22, 40, -1, 35, 22, 20, 32, 35, 21, 19, 32, 36, 36, -1, 20, 29, 22, 18, 35, 35, 22, 36, 38, 29, 37, 23, 18, 26, 29, 22, 21, 25, 33, 32, 2, 20, 32, 29, 21, 36, 37, 18, 30, 26, 31, 18, 37, 38, 24, 31, 22, 40, 35, 18, 31, 28, 21, 30, 24, 33, 25, 18, 36, 22, 35, 22, 22, 29, 37, 26, 30, 22, 20, 18, 29, 30, 44, 45, 46, 47, 48, -1, 49, 47, 20, 30, 28, 31);
const int HUD_LABEL_AT[29] = int[29](0, 5, 9, 13, 17, 24, 34, 41, 46, 56, 66, 72, 78, 80, 82, 86, 93, 96, 99, 103, 106, 111, 115, 119, 123, 127, 131, 133, 135);
// Right edge in font texels, reset at each word. Checked against UI_ADV by FxPackTest.
const int HUD_LABEL_ENDS[135] = int[135](39, 80, 128, 162, 203, 39, 77, 106, 135, 39, 71, 109, 143, 39, 80, 121, 156, 32, 71, 105, 143, 183, 215, 253, 54, 86, 124, 159, 171, 205, 246, 259, 298, 332, 34, 66, 105, 139, 152, 193, 232, 39, 77, 111, 150, 189, 39, 71, 125, 137, 171, 203, 242, 283, 317, 355, 34, 75, 109, 143, 155, 194, 223, 255, 293, 327, 34, 66, 100, 138, 167, 201, 30, 68, 81, 110, 142, 180, 39, 73, 41, 74, 39, 80, 109, 147, 34, 68, 106, 154, 167, 206, 244, 34, 72, 112, 39, 71, 125, 34, 72, 111, 146, 38, 86, 126, 34, 73, 111, 145, 177, 34, 66, 98, 127, 34, 47, 95, 127, 39, 77, 106, 154, 57, 114, 171, 228, 57, 69, 126, 183, 39, 87, 35, 74);

/** Per pixel HUD context. */
struct Hud {
    int guiScale;
    vec2 p;      // HUD space position
    float px;    // one pixel in HUD units
    float aspect;
    float now;
    float glow;  // 1 full, 0.5 reduced intensity
    float fade;  // page freshness
    float k;     // widget scale for narrow screens
};

// ------------------------------------------------------------------ Shapes

/** Coverage of a signed distance (HUD units), anti-aliased over one pixel. */
float hudCover(float d, float px) {
    return clamp(0.5 - d / px, 0.0, 1.0);
}

/** Slanted box (parallelogram): k shifts x per unit up, so k > 0 leans like "/". */
float hudPara(vec2 p, vec2 c, vec2 h, float k) {
    vec2 q = p - c;
    q.x += q.y * k;
    vec2 d = abs(q) - h;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

float hudBox(vec2 p, vec2 c, vec2 h) {
    vec2 d = abs(p - c) - h;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

float hudHex(vec2 p, float r) {
    const vec3 k = vec3(-0.866025404, 0.5, 0.577350269);
    p = abs(p.yx);
    p -= 2.0 * min(dot(k.xy, p), 0.0) * k.xy;
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}

float hudDiamond(vec2 p, vec2 c, float r) {
    vec2 q = abs(p - c);
    return (q.x + q.y - r) * 0.7071;
}

/** Five pointed star, point up (HUD y is down). */
float hudStar(vec2 p, float r) {
    const vec2 k1 = vec2(0.809016994375, -0.587785252292);
    const vec2 k2 = vec2(-k1.x, k1.y);
    p.y = -p.y;
    p.x = abs(p.x);
    p -= 2.0 * max(dot(k1, p), 0.0) * k1;
    p -= 2.0 * max(dot(k2, p), 0.0) * k2;
    p.x = abs(p.x);
    p.y -= r;
    vec2 ba = 0.45 * vec2(-k1.y, k1.x) - vec2(0.0, 1.0);
    float h = clamp(dot(p, ba) / dot(ba, ba), 0.0, r);
    return length(p - ba * h) * sign(p.y * ba.x - p.x * ba.y);
}

float hudSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-9), 0.0, 1.0);
    return length(pa - ba * h);
}

void hudOver(inout vec3 color, vec3 c, float a) {
    color = mix(color, c, clamp(a, 0.0, 1.0));
}

/** Soft halo outside a shape (d > 0) for the fake bloom (the HUD is drawn after bloom). */
float hudHalo(float d, float width) {
    return exp(-max(d, 0.0) / max(width, 1e-5));
}

float hudEaseOut(float t) {
    t = clamp(t, 0.0, 1.0);
    return 1.0 - (1.0 - t) * (1.0 - t) * (1.0 - t);
}

float hudEaseBack(float t) {
    t = clamp(t, 0.0, 1.0);
    float c = 1.9;
    float u = t - 1.0;
    return 1.0 + (c + 1.0) * u * u * u + c * u * u;
}

/** Decaying pop for a stamp age (1 at the stamp, 0 after ~len ticks). */
float hudPop(float age, float len) {
    return age < 0.0 ? 0.0 : exp(-age * 4.0 / max(len, 1.0));
}

// ------------------------------------------------------------------ Digits and labels

int hudPow10(int e) {
    const int POW10[7] = int[7](1, 10, 100, 1000, 10000, 100000, 1000000);
    return POW10[clamp(e, 0, 6)];
}

int hudDigits(int v) {
    if (v < 1000) return v < 10 ? 1 : (v < 100 ? 2 : 3);
    if (v < 100000) return v < 10000 ? 4 : 5;
    return v < 1000000 ? 6 : 7;
}

int hudDigitAt(int v, int n, int i) {
    if (i < 0 || i >= n) return -1;
    return (v / hudPow10(n - 1 - i)) % 10;
}

// ------------------------------------------------------------------ Ranks

/** Rank letter(s): 1 D, 2 C, 3 B, 4 A, 5 S, 6 SS. */
int hudRankGlyph(int rank) {
    if (rank <= 1) return HUD_G_A + 3;
    if (rank == 2) return HUD_G_A + 2;
    if (rank == 3) return HUD_G_A + 1;
    if (rank == 4) return HUD_G_A;
    return HUD_G_A + 18;
}

/** Rank colors: the middle tones of the pack's boss bars (gray, green, blue, purple, yellow, pink). */
vec3 hudRankColor(int rank) {
    if (rank <= 1) return vec3(187.0, 187.0, 187.0) / 255.0;
    if (rank == 2) return vec3(71.0, 208.0, 9.0) / 255.0;
    if (rank == 3) return vec3(37.0, 205.0, 227.0) / 255.0;
    if (rank == 4) return vec3(144.0, 16.0, 218.0) / 255.0;
    if (rank == 5) return vec3(245.0, 190.0, 37.0) / 255.0;
    return vec3(225.0, 94.0, 166.0) / 255.0;
}
#endif
