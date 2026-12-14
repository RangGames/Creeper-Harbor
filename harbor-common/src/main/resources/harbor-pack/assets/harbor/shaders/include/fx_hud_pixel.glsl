#ifndef HARBOR_FX_HUD_PIXEL_GLSL
#define HARBOR_FX_HUD_PIXEL_GLSL
#include <harbor:fx_hud_kit.glsl>

// Pixel art kit of the shader HUD (harbor:fx_hud.glsl). Everything is laid out in GUI pixels at the
// vanilla automatic GUI scale and sampled without filtering from the UI atlas
// (textures/effect/fx_ui.png): the fishing gauge sprites, and a font strip in the HUD glyph order
// (0-9, % x / : . + - !, A-Z) so the kit's label tables (HUD_LABEL_*) index it directly. The strip
// is Pretendard at 8 texels per GUI pixel (harbor-tools/scripts/hud_font_strip.py): text starts on
// a GUI pixel and runs on by the glyphs' own advances (chat font tracking), drawn at screen
// resolution and filtered over each screen pixel; small text gets the text shader's coverage gamma.
// Frames and bars follow the server pack's UI: a one pixel cream rim with the corner pixels left
// out, a plum panel behind, two tone fills (body, one darker row at the bottom). Colors are the
// pack's own (its gauges, arrows and marks).
uniform sampler2D UiSampler;

// Sprites: atlas x, y, width, height
const ivec4 UI_FRAME = ivec4(0, 0, 184, 9);          // tension track inside its frame
const ivec4 UI_SAFE = ivec4(0, 9, 182, 7);           // safe zone fill
const ivec4 UI_DANGER = ivec4(0, 16, 182, 7);        // danger zone fill
const ivec4 UI_PROGRESS = ivec4(0, 23, 182, 5);      // progress track
const ivec4 UI_PROGRESS_FILL = ivec4(0, 28, 182, 5);
const ivec4 UI_HINT = ivec4(0, 33, 72, 9);           // key hint chip (its "SHIFT REEL IN" drawn with the font)
const ivec4 UI_NEEDLE = ivec4(72, 33, 14, 22);       // fish riding the needle

// Font strip: glyph g is UI_ADV[g] texels wide (advance, UI_HI_R texels per GUI pixel) and
// UI_GLYPH_H GUI pixels tall (cap height); its pen origin on the cap line is the atlas texel
// (UI_HI_X[g], UI_HI_Y[g]), with UI_HI_PAD clear texels around every cell. Numbers use a fixed
// pitch of UI_NUM_ADV texels, each digit centred in it.
const int UI_GLYPH_H = 5;
const int UI_GLYPH_COUNT = 44;
const int UI_HI_R = 8;
const int UI_HI_PAD = 8;
const int UI_ADV[44] = int[44](35, 25, 33, 34, 35, 34, 34, 31, 34, 34, 51, 29, 19, 14, 14, 35, 24, 15, 38, 34, 39, 38, 32, 30, 40, 39, 13, 29, 35, 29, 48, 39, 41, 34, 41, 34, 34, 34, 38, 38, 54, 36, 37, 34);
const int UI_HI_X[44] = int[44](8, 59, 100, 149, 199, 250, 300, 350, 397, 447, 8, 75, 120, 155, 185, 215, 266, 306, 337, 391, 441, 8, 62, 110, 156, 212, 267, 296, 341, 392, 437, 8, 63, 120, 170, 227, 277, 327, 377, 431, 8, 78, 130, 183);
const int UI_HI_Y[44] = int[44](72, 72, 72, 72, 72, 72, 72, 72, 72, 72, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 128, 184, 184, 184, 184, 184, 184, 184, 184, 184, 184, 240, 240, 240, 240, 240, 240, 240, 240, 240, 296, 296, 296, 296);
const int UI_NUM_ADV = 35;
const int UI_SPACE_ADV = 12;

// Palette
const vec3 UI_WHITE = vec3(1.0);
const vec3 UI_RIM = vec3(243.0, 244.0, 231.0) / 255.0;    // frame and bar outline (cream)
const vec3 UI_ICE = vec3(243.0, 229.0, 194.0) / 255.0;    // secondary ink (warm cream)
const vec3 UI_BLACK = vec3(35.0, 26.0, 33.0) / 255.0;     // outlines of pips, stars and badges (deep plum)
const vec3 UI_NAVY = vec3(74.0, 51.0, 68.0) / 255.0;      // panel (plum)
const vec3 UI_TRACK = vec3(53.0, 36.0, 47.0) / 255.0;     // empty part of a bar
const float UI_GLASS = 230.0 / 255.0;
const vec3 UI_CHIP_BG = vec3(35.0, 26.0, 33.0) / 255.0;
const float UI_CHIP_A = 0.62;
const vec3 UI_CYAN = vec3(31.0, 255.0, 231.0) / 255.0;
const vec3 UI_SHADOW = vec3(0.10, 0.07, 0.09);

/** Tones of one color: hi = light accent (ink, upper halves), mid = fill, lo = the fill's darker bottom row. */
struct UiPal {
    vec3 hi;
    vec3 mid;
    vec3 lo;
};

/** Green: the safe zone sprite and the pack's green gauge. */
UiPal uiGreen() {
    return UiPal(vec3(210.0, 224.0, 119.0) / 255.0, vec3(164.0, 194.0, 99.0) / 255.0, vec3(141.0, 177.0, 93.0) / 255.0);
}

/** Red: the danger zone sprite. */
UiPal uiRed() {
    return UiPal(vec3(232.0, 148.0, 138.0) / 255.0, vec3(208.0, 96.0, 90.0) / 255.0, vec3(168.0, 68.0, 80.0) / 255.0);
}

/** Yellow: the pack's warning mark. */
UiPal uiGold() {
    return UiPal(vec3(251.0, 224.0, 138.0) / 255.0, vec3(248.0, 208.0, 92.0) / 255.0, vec3(217.0, 165.0, 62.0) / 255.0);
}

/** Blue: the pack's blue gauge. */
UiPal uiBlue() {
    return UiPal(vec3(191.0, 214.0, 240.0) / 255.0, vec3(132.0, 178.0, 227.0) / 255.0, vec3(108.0, 159.0, 214.0) / 255.0);
}

/** Purple. */
UiPal uiPurple() {
    return UiPal(vec3(200.0, 168.0, 220.0) / 255.0, vec3(168.0, 132.0, 208.0) / 255.0, vec3(128.0, 88.0, 156.0) / 255.0);
}

/** Pink: the pack's pink gauge. */
UiPal uiPink() {
    return UiPal(vec3(232.0, 183.0, 172.0) / 255.0, vec3(200.0, 124.0, 134.0) / 255.0, vec3(163.0, 91.0, 112.0) / 255.0);
}

/** Gray: the rim cream and its shades. */
UiPal uiGray() {
    return UiPal(vec3(243.0, 244.0, 231.0) / 255.0, vec3(201.0, 198.0, 184.0) / 255.0, vec3(154.0, 151.0, 138.0) / 255.0);
}

/** Unlit pips and stars: a little lighter than the panel. */
UiPal uiDim() {
    return UiPal(vec3(115.0, 90.0, 107.0) / 255.0, vec3(94.0, 70.0, 87.0) / 255.0, vec3(58.0, 39.0, 51.0) / 255.0);
}

/** Damage trail: warm white. */
UiPal uiWarm() {
    return UiPal(vec3(255.0, 250.0, 240.0) / 255.0, vec3(243.0, 229.0, 194.0) / 255.0, vec3(196.0, 154.0, 108.0) / 255.0);
}

/**
 * Palette of a base color (a grade, rank or theme color from content): the pack bar family whose
 * hue is nearest, so every HUD color comes from the resource pack's own bars. Greys go to gray.
 */
UiPal uiTone(vec3 c) {
    float hi = max(c.r, max(c.g, c.b));
    float lo = min(c.r, min(c.g, c.b));
    if (hi - lo < 0.15) return uiGray();
    float d = hi - lo;
    float h = hi == c.r ? mod((c.g - c.b) / d, 6.0) : hi == c.g ? (c.b - c.r) / d + 2.0 : (c.r - c.g) / d + 4.0;
    h *= 60.0;
    if (h < 20.0 || h >= 345.0) return uiRed();
    if (h < 70.0) return uiGold();
    if (h < 165.0) return uiGreen();
    if (h < 255.0) return uiBlue();
    if (h < 300.0) return uiPurple();
    return uiPink();
}

UiPal uiFlash(UiPal p, float f) {
    f = clamp(f, 0.0, 1.0) * 0.85;
    return UiPal(mix(p.hi, UI_WHITE, f), mix(p.mid, UI_WHITE, f), mix(p.lo, UI_WHITE, f));
}

UiPal uiMix(UiPal a, UiPal b, float t) {
    return UiPal(mix(a.hi, b.hi, t), mix(a.mid, b.mid, t), mix(a.lo, b.lo, t));
}

// Sub-pixel position of this fragment within its GUI pixel and the HUD pixel size (uiSetup), for
// drawing the font strip at screen resolution.
vec2 uiFrac = vec2(0.5);
float uiFs = 2.0;

/** This fragment in GUI pixels. */
struct Px {
    ivec2 g;    // GUI pixel
    ivec2 gui;  // GUI size
    float a;    // page freshness
};

/**
 * HUD pixel size: half the vanilla automatic GUI scale (the largest leaving 320x240 GUI pixels),
 * rounded up, but never below 2 (small windows drew it at 1, too small to read). The full
 * automatic scale drew everything twice too large for players on the usual GUI scale (2 at
 * 1080p); the shader cannot read the player's own setting.
 */
int uiScale(vec2 screen) {
    int s = 1;
    for (int i = 2; i <= 8; i++) {
        if (screen.x < 320.0 * float(i) || screen.y < 240.0 * float(i)) break;
        s = i;
    }
    return max(2, (s + 1) / 2);
}

Px uiSetup(Hud u) {
    vec2 screen = floor(vec2(u.aspect, 1.0) / u.px + 0.5);
    float fs = float(uiScale(screen));
    Px x;
    vec2 gp = u.p / u.px / fs;
    x.g = ivec2(floor(gp));
    uiFrac = gp - floor(gp);
    uiFs = fs;
    x.gui = ivec2(ceil(screen / fs));
    x.a = u.fade;
    return x;
}

/** Center of a GUI pixel rectangle edge in HUD units (for vector overlays such as the arrows). */
vec2 uiToHud(Hud u, vec2 gui) {
    vec2 screen = floor(vec2(u.aspect, 1.0) / u.px + 0.5);
    return gui * float(uiScale(screen)) * u.px;
}

bool uiIn(ivec2 q, ivec2 size) {
    return q.x >= 0 && q.y >= 0 && q.x < size.x && q.y < size.y;
}

/** One pixel jolt left/right while a pop is fresh (hits, warnings). */
int uiJolt(float pop, float age) {
    return pop > 0.08 ? (fract(age * 0.5) < 0.5 ? -1 : 1) : 0;
}

// ------------------------------------------------------------------ Sprites and text

/** Pixel q of a sprite (transparent outside it). */
vec4 uiSprite(ivec4 s, ivec2 q) {
    if (q.x < 0 || q.y < 0 || q.x >= s.z || q.y >= s.w) return vec4(0.0);
    return texelFetch(UiSampler, s.xy + q, 0);
}

void uiOver(inout vec3 color, vec4 c, float a) {
    hudOver(color, c.rgb, c.a * a);
}

/** Advance of glyph g in strip texels (a space for -1). */
int uiAdv(int g) {
    return g < 0 || g >= UI_GLYPH_COUNT ? UI_SPACE_ADV : UI_ADV[g];
}

/** Width of glyph g in GUI pixels, rounded up. */
int uiGlyphW(int g) {
    return (uiAdv(g) + UI_HI_R - 1) / UI_HI_R;
}

/** Strip texel t of glyph g (pen origin), clear outside its cell. */
float uiHiTexel(int g, ivec2 t) {
    if (t.x < -UI_HI_PAD || t.y < -UI_HI_PAD || t.x >= UI_ADV[g] + UI_HI_PAD || t.y >= UI_GLYPH_H * UI_HI_R + UI_HI_PAD) return 0.0;
    return texelFetch(UiSampler, ivec2(UI_HI_X[g], UI_HI_Y[g]) + t, 0).a;
}

float uiHiBilinear(int g, vec2 t) {
    vec2 tt = t - 0.5;
    ivec2 b = ivec2(floor(tt));
    vec2 f = tt - vec2(b);
    return mix(mix(uiHiTexel(g, b), uiHiTexel(g, b + ivec2(1, 0)), f.x),
               mix(uiHiTexel(g, b + ivec2(0, 1)), uiHiTexel(g, b + ivec2(1, 1)), f.x), f.y);
}

/**
 * Linear coverage of glyph g over a screen pixel centred on strip position t (texels from the pen
 * origin) that spans dens texels: a box over whole texels when it spans two or more, else one
 * bilinear tap.
 */
float uiHiCov(int g, vec2 t, float dens) {
    if (g < 0 || g >= UI_GLYPH_COUNT) return 0.0;
    float edge = float(UI_HI_PAD) + dens;
    if (t.x < -edge || t.y < -edge || t.x > float(UI_ADV[g]) + edge || t.y > float(UI_GLYPH_H * UI_HI_R) + edge) return 0.0;
    if (dens < 1.75) return uiHiBilinear(g, t);
    int n = min(int(dens + 0.5), 4);
    ivec2 b = ivec2(floor(t - 0.5 * float(n) + 0.5));
    float sum = 0.0;
    for (int j = 0; j < 4; j++) {
        if (j >= n) break;
        for (int i = 0; i < 4; i++) {
            if (i >= n) break;
            sum += uiHiTexel(g, b + ivec2(i, j));
        }
    }
    return sum / float(n * n);
}

/** Strip position of this fragment for text drawn m times larger from q's origin. */
vec2 uiHiPos(ivec2 q, int m) {
    return (vec2(q) + uiFrac) / float(m) * float(UI_HI_R);
}

/** Strip texels one screen pixel spans at size m. */
float uiHiDens(int m) {
    return float(UI_HI_R) / (uiFs * float(m));
}

/** Final coverage: the text shader's gamma for small text, a softer one for large. */
float uiHiShape(float cov, int m) {
    cov = clamp(cov, 0.0, 1.0);
    return uiFs * float(m) <= 2.5 ? sqrt(cov) : pow(cov, 0.8);
}

/** Text rows (in GUI pixels at size m) worth sampling: the caps plus the filter margin. */
bool uiHiRows(ivec2 q, int m) {
    return q.y >= -m && q.y < (UI_GLYPH_H + 1) * m;
}

/** Coverage of one glyph drawn m times larger with its pen origin at the origin of q. */
float uiGlyphAt(ivec2 q, int g, int m) {
    if (g < 0 || g >= UI_GLYPH_COUNT || !uiHiRows(q, m) || q.x < -m) return 0.0;
    return uiHiShape(uiHiCov(g, uiHiPos(q, m), uiHiDens(m)), m);
}

int uiLabelWidth(int label) {
    int n = hudLabelLen(label);
    int w = 0;
    for (int i = 0; i < 16; i++) {
        if (i >= n) break;
        w += uiAdv(hudLabelChar(label, i));
    }
    return (w + UI_HI_R - 1) / UI_HI_R;
}

/**
 * Coverage of a run of glyphs at strip x: only the glyph k under x (starting at strip x s), so each
 * run samples the atlas once. Callers find k and s in a loop that only adds advances; sampling
 * every glyph inside those loops made the HUD shader too large for the players' drivers (the
 * whole post effect failed to load).
 */
float uiRunCov(int g, float x, float s, float dens, float y) {
    return uiHiCov(g, vec2(x - s, y), dens);
}

/** Coverage of a label (q from its top left, m = pixel size). */
float uiLabelAt(ivec2 q, int label, int m) {
    if (!uiHiRows(q, m) || q.x < -m) return 0.0;
    vec2 t = uiHiPos(q, m);
    int n = hudLabelLen(label);
    // Glyph k under t.x (n past the end), starting at s
    int k = 0;
    float s = 0.0;
    for (int i = 0; i < 16; i++) {
        if (i >= n) break;
        float a = float(uiAdv(hudLabelChar(label, i)));
        if (t.x < s + a) break;
        s += a;
        k++;
    }
    int g = k < n ? hudLabelChar(label, k) : -2;
    return uiHiShape(uiRunCov(g, t.x, s, uiHiDens(m), t.y), m);
}

/** Width of a number (fixed digit pitch). */
int uiNumberWidth(int value, int minDigits) {
    int n = max(hudDigits(max(value, 0)), minDigits);
    return (n * UI_NUM_ADV + UI_HI_R - 1) / UI_HI_R;
}

/** Coverage of a number (q from its top left, m = pixel size). */
float uiNumberAt(ivec2 q, int value, int minDigits, int m) {
    if (!uiHiRows(q, m) || q.x < -m) return 0.0;
    vec2 t = uiHiPos(q, m);
    int v = max(value, 0);
    int n = max(hudDigits(v), minDigits);
    int i = clamp(int(floor(t.x / float(UI_NUM_ADV))), 0, n - 1);
    float local = t.x - float(i * UI_NUM_ADV);
    int d = hudDigitAt(v, n, i);
    return uiHiShape(uiHiCov(d, vec2(local - 0.5 * float(UI_NUM_ADV - UI_ADV[d]), t.y), uiHiDens(m)), m);
}

/** Text ink with a vanilla style drop shadow (cov here, shadow = cov one text pixel up-left). */
void uiInk(inout vec3 color, float cov, float shadow, vec3 c, float a) {
    hudOver(color, UI_SHADOW, shadow * (1.0 - cov) * 0.7 * a);
    hudOver(color, c, cov * a);
}

void uiLabel(inout vec3 color, ivec2 q, int label, int m, vec3 c, float a) {
    uiInk(color, uiLabelAt(q, label, m), uiLabelAt(q - ivec2(m), label, m), c, a);
}

void uiNumber(inout vec3 color, ivec2 q, int value, int minDigits, int m, vec3 c, float a) {
    uiInk(color, uiNumberAt(q, value, minDigits, m), uiNumberAt(q - ivec2(m), value, minDigits, m), c, a);
}

void uiChar(inout vec3 color, ivec2 q, int g, int m, vec3 c, float a) {
    uiInk(color, uiGlyphAt(q, g, m), uiGlyphAt(q - ivec2(m), g, m), c, a);
}

// ------------------------------------------------------------------ Frames and bars

/**
 * Panel in the pack's window style: a 1 px rim (rimHi on the top half, rimLo below) around a plum
 * inside. Corners as on the pack's windows: the corner pixel and its two neighbours stay empty and
 * one rim pixel sits on the diagonal, so the rim is one pixel thick all the way round.
 */
void uiPanel(inout vec3 color, ivec2 q, ivec2 size, vec3 rimHi, vec3 rimLo, float a) {
    if (!uiIn(q, size)) return;
    ivec2 m = min(q, size - 1 - q);
    if (m.x + m.y <= 1) return;
    if (min(m.x, m.y) == 0 || (m.x == 1 && m.y == 1)) {
        hudOver(color, q.y < size.y / 2 ? rimHi : rimLo, a);
    } else {
        hudOver(color, UI_NAVY, UI_GLASS * a);
    }
}

void uiPanelPlain(inout vec3 color, ivec2 q, ivec2 size, float a) {
    uiPanel(color, q, size, UI_RIM, UI_RIM, a);
}

/** Fill pixel of row iq.y in a fill ih rows tall: the body, and one darker row at the bottom. */
void uiFillPx(inout vec3 color, ivec2 iq, int ih, UiPal p, float a) {
    vec3 c = iq.y == ih - 1 && ih > 1 ? p.lo : p.mid;
    hudOver(color, c, a);
}

/** Segment cell of the small gauges: 5 px of fill and a 1 px gap, the same in every gauge. */
const int UI_CELL = 6;

/** Outer width of a segmented gauge with uniform cells (UI_CELL) and its outline. */
int uiSegWidth(int segs) {
    return segs * UI_CELL - 1 + 2;
}

/**
 * Bar in the pack's gauge style: cream outline without its corner pixels, dark track, the fill
 * (value), the damage trail (value .. trail, warm cream) and 1 px segment gaps. Segments are whole
 * cells of (inner width + 1) / segs pixels, so every cell is the same width (size bars with
 * {@link #uiSegWidth}).
 */
void uiBar(inout vec3 color, ivec2 q, ivec2 size, float value, float trail, UiPal p, int segs, float a) {
    if (!uiIn(q, size)) return;
    ivec2 iq = q - 1;
    ivec2 is = size - 2;
    if (!uiIn(iq, is)) {
        bool corner = (q.x == 0 || q.x == size.x - 1) && (q.y == 0 || q.y == size.y - 1);
        if (!corner) hudOver(color, UI_RIM, a);
        return;
    }
    hudOver(color, UI_TRACK, UI_GLASS * a);
    int n = int(floor(clamp(value, 0.0, 1.0) * float(is.x) + 0.5));
    int tn = int(floor(clamp(trail, 0.0, 1.0) * float(is.x) + 0.5));
    if (iq.x < n) {
        uiFillPx(color, iq, is.y, p, a);
    } else if (iq.x < tn) {
        uiFillPx(color, iq, is.y, uiWarm(), a);
    }
    if (segs > 1) {
        int stride = max((is.x + 1) / segs, 2);
        if ((iq.x + 1) % stride == 0 && iq.x < segs * stride - 1) {
            hudOver(color, UI_TRACK, 0.5 * a);
        }
    }
}

/** Rounded key chip around a label (the hint's SHIFT box): 7 px tall, the label in c. */
int uiChipWidth(int label) {
    return uiLabelWidth(label) + 6;
}

void uiChip(inout vec3 color, ivec2 q, int label, vec3 c, float a) {
    ivec2 size = ivec2(uiChipWidth(label), 7);
    if (!uiIn(q, size)) return;
    bool corner = (q.x == 0 || q.x == size.x - 1) && (q.y == 0 || q.y == size.y - 1);
    if (!corner) hudOver(color, UI_CHIP_BG, UI_CHIP_A * a);
    hudOver(color, c, uiLabelAt(q - ivec2(3, 1), label, 1) * a);
}

/** Diamond pip of radius r around c: black outline, fill (light top half). */
void uiDiamond(inout vec3 color, ivec2 q, int r, UiPal p, float a) {
    int d = abs(q.x) + abs(q.y);
    if (d > r) return;
    if (d == r) {
        hudOver(color, UI_BLACK, a);
    } else {
        hudOver(color, q.y < 0 ? p.hi : q.y == 0 ? p.mid : p.lo, a);
    }
}

/**
 * The fish tooltip's star (textures/font/stars.png, harbor:ui \uE110 / \uE111), 8x8 pixel for
 * pixel (q from its top left). Lit = the filled gold star, otherwise the empty brown one; flash
 * whitens the lit star as it pops in.
 */
void uiPackStar(inout vec3 color, ivec2 q, bool lit, float flash, float a) {
    if (q.x < 0 || q.y < 0 || q.x > 7 || q.y > 7) return;
    // One hex digit per pixel, left column in the top digit: 0 clear, 1-5 the filled star's tones
    const int rows[8] = int[8](0x00011000, 0x00111100, 0x11221444, 0x11234444,
                               0x51144245, 0x01444440, 0x04455440, 0x05500550);
    int k = (rows[q.y] >> ((7 - q.x) * 4)) & 15;
    if (k == 0) return;
    vec3 c = vec3(121.0, 94.0, 83.0) / 255.0;
    if (lit) {
        c = k == 1 ? vec3(254.0, 241.0, 100.0)
          : k == 2 ? vec3(252.0, 250.0, 183.0)
          : k == 3 ? vec3(245.0, 246.0, 228.0)
          : k == 4 ? vec3(246.0, 221.0, 86.0)
          : vec3(244.0, 173.0, 35.0);
        c = mix(c / 255.0, UI_WHITE, clamp(flash, 0.0, 1.0) * 0.85);
    }
    hudOver(color, c, a);
}

// ------------------------------------------------------------------ Rank badge

int uiRankGlyph(int rank) {
    return hudRankGlyph(rank);
}

/** Octagon level of q around the center of a size x size badge (0 center .. R edge). */
int uiOctLevel(ivec2 q, int size) {
    int R = size / 2;
    ivec2 d = abs(q - ivec2(R));
    return max(max(d.x, d.y), d.x + d.y - R / 2);
}

/**
 * Rank badge, 27x27 octagon (q from its top left): black outline, two pixel rim in the rank color,
 * dark core and the letters at 2x. pop (1 right after a rank change) flashes it and sends a ring
 * out; S and above get a dashed ring that walks around.
 */
void uiBadge(inout vec3 color, ivec2 q, int rank, vec3 col, float pop, float now, float a) {
    const int SIZE = 27;
    int R = SIZE / 2;
    int lv = uiOctLevel(q, SIZE);
    UiPal p = uiFlash(uiTone(col), pop);
    // Rings outside: rank-up shock ring, S+ dashes
    if (lv > R) {
        int ring = R + 2 + int((1.0 - pop) * 8.0);
        if (pop > 0.05 && lv == ring) hudOver(color, p.hi, pop * a);
        if (rank >= 5 && lv == R + 2) {
            int walk = int(floor(now * 0.5));
            if (((q.x + q.y * 3 + walk) / 3) % 2 == 0) hudOver(color, p.mid, 0.9 * a);
        }
        return;
    }
    if (lv == R) {
        hudOver(color, UI_BLACK, a);
    } else if (lv >= R - 2) {
        hudOver(color, q.y < R ? p.hi : p.lo, a);
    } else if (lv == R - 3) {
        hudOver(color, UI_BLACK, a);
    } else {
        hudOver(color, mix(UI_NAVY, col * 0.25, 0.4), 0.92 * a);
    }
    int g = uiRankGlyph(rank);
    vec3 ink = mix(mix(UI_WHITE, col, 0.2), UI_WHITE, pop);
    if (rank >= 6) {
        // SS: two letters side by side, no gap
        int w = uiGlyphW(g) * 2;
        ivec2 o = ivec2(R - w, R - 5);
        float cov = max(uiGlyphAt(q - o, g, 2), uiGlyphAt(q - o - ivec2(w, 0), g, 2));
        float sh = max(uiGlyphAt(q - o - 2, g, 2), uiGlyphAt(q - o - ivec2(w + 2, 2), g, 2));
        uiInk(color, cov, sh, ink, a);
    } else {
        uiChar(color, q - ivec2(R - uiGlyphW(g), R - 5), g, 2, ink, a);
    }
}
#endif
