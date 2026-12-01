#ifndef HARBOR_FX_HUD_PIXEL_GLSL
#define HARBOR_FX_HUD_PIXEL_GLSL
#include <harbor:fx_hud_kit.glsl>

// Pixel art kit of the shader HUD (harbor:fx_hud.glsl). Everything is laid out in GUI pixels at the
// vanilla automatic GUI scale and sampled without filtering from the UI atlas
// (textures/effect/fx_ui.png): the fishing gauge sprites, and a 5 px font strip in the HUD glyph
// order (0-9, % x / : . + - !, A-Z) so the kit's label tables (HUD_LABEL_*) index it directly.
// Frames and bars are drawn in the same palette: white / ice rim, black line, translucent navy with
// a teal top row, three tone fills (light top row, dark bottom row).
uniform sampler2D UiSampler;

// Sprites: atlas x, y, width, height
const ivec4 UI_FRAME = ivec4(0, 0, 184, 9);          // tension track inside its frame
const ivec4 UI_SAFE = ivec4(0, 9, 182, 7);           // safe zone fill
const ivec4 UI_DANGER = ivec4(0, 16, 182, 7);        // danger zone fill
const ivec4 UI_PROGRESS = ivec4(0, 23, 182, 5);      // progress track
const ivec4 UI_PROGRESS_FILL = ivec4(0, 28, 182, 5);
const ivec4 UI_HINT = ivec4(0, 33, 72, 9);           // "SHIFT REEL IN" key hint
const ivec4 UI_NEEDLE = ivec4(72, 33, 14, 22);       // fish riding the needle

// Font strip: glyph g at (UI_GLYPH_X[g], UI_GLYPH_Y), UI_GLYPH_W[g] wide, 5 tall, 1 px spacing
const int UI_GLYPH_Y = 56;
const int UI_GLYPH_H = 5;
const int UI_GLYPH_COUNT = 44;
const int UI_GLYPH_X[44] = int[44](0, 6, 12, 18, 24, 30, 36, 42, 48, 54, 60, 66, 70, 76, 78, 80, 84, 88, 90, 96, 102, 108, 114, 120, 126, 132, 138, 142, 148, 154, 160, 166, 172, 178, 184, 190, 196, 202, 208, 214, 220, 226, 232, 238);
const int UI_GLYPH_W[44] = int[44](5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 1, 1, 3, 3, 1, 5, 5, 5, 5, 5, 5, 5, 5, 3, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5, 5);
const int UI_SPACE_W = 2;

// Palette
const vec3 UI_WHITE = vec3(1.0);
const vec3 UI_ICE = vec3(214.0, 229.0, 243.0) / 255.0;
const vec3 UI_BLACK = vec3(0.0);
const vec3 UI_NAVY = vec3(27.0, 32.0, 55.0) / 255.0;
const vec3 UI_TEAL = vec3(47.0, 98.0, 116.0) / 255.0;
const float UI_GLASS = 170.0 / 255.0;
const vec3 UI_CHIP_BG = vec3(0.0, 27.0, 47.0) / 255.0;
const float UI_CHIP_A = 0.62;
const vec3 UI_CYAN = vec3(31.0, 255.0, 231.0) / 255.0;
const vec3 UI_SHADOW = vec3(0.04, 0.05, 0.09);

/** Three tone fill: top row, middle rows, bottom row. */
struct UiPal {
    vec3 hi;
    vec3 mid;
    vec3 lo;
};

/** Green: the safe zone sprite and the pack's green / experience bars. */
UiPal uiGreen() {
    return UiPal(vec3(143.0, 255.0, 31.0) / 255.0, vec3(71.0, 208.0, 9.0) / 255.0, vec3(0.0, 133.0, 66.0) / 255.0);
}

/** Red: the danger zone sprite (the pack's red boss bar shares the middle tone). */
UiPal uiRed() {
    return UiPal(vec3(248.0, 110.0, 25.0) / 255.0, vec3(217.0, 51.0, 22.0) / 255.0, vec3(163.0, 16.0, 29.0) / 255.0);
}

/** Yellow: the pack's yellow boss bar. */
UiPal uiGold() {
    return UiPal(vec3(255.0, 228.0, 92.0) / 255.0, vec3(245.0, 190.0, 37.0) / 255.0, vec3(163.0, 86.0, 8.0) / 255.0);
}

/** Cyan: the pack's blue boss bar. */
UiPal uiBlue() {
    return UiPal(vec3(143.0, 243.0, 255.0) / 255.0, vec3(37.0, 205.0, 227.0) / 255.0, vec3(8.0, 99.0, 148.0) / 255.0);
}

/** Purple: the pack's purple boss bar. */
UiPal uiPurple() {
    return UiPal(vec3(199.0, 125.0, 255.0) / 255.0, vec3(144.0, 16.0, 218.0) / 255.0, vec3(68.0, 9.0, 145.0) / 255.0);
}

/** Pink: the pack's pink boss bar. */
UiPal uiPink() {
    return UiPal(vec3(255.0, 159.0, 210.0) / 255.0, vec3(225.0, 94.0, 166.0) / 255.0, vec3(126.0, 8.0, 148.0) / 255.0);
}

/** Gray: the pack's white boss bar. */
UiPal uiGray() {
    return UiPal(vec3(242.0, 242.0, 242.0) / 255.0, vec3(187.0, 187.0, 187.0) / 255.0, vec3(111.0, 111.0, 111.0) / 255.0);
}

/** Unlit pips and stars: the pack's boss bar background. */
UiPal uiDim() {
    return UiPal(vec3(71.0, 71.0, 71.0) / 255.0, vec3(52.0, 52.0, 52.0) / 255.0, vec3(31.0, 31.0, 31.0) / 255.0);
}

/** Damage trail: warm white. */
UiPal uiWarm() {
    return UiPal(vec3(255.0, 250.0, 240.0) / 255.0, vec3(255.0, 226.0, 184.0) / 255.0, vec3(196.0, 154.0, 108.0) / 255.0);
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

/** This fragment in GUI pixels. */
struct Px {
    ivec2 g;    // GUI pixel
    ivec2 gui;  // GUI size
    float a;    // page freshness
};

/**
 * HUD pixel size: half the vanilla automatic GUI scale (the largest leaving 320x240 GUI pixels),
 * rounded up. The full automatic scale drew everything twice too large for players on the usual
 * GUI scale (2 at 1080p); the shader cannot read the player's own setting.
 */
int uiScale(vec2 screen) {
    int s = 1;
    for (int i = 2; i <= 8; i++) {
        if (screen.x < 320.0 * float(i) || screen.y < 240.0 * float(i)) break;
        s = i;
    }
    return max(1, (s + 1) / 2);
}

Px uiSetup(Hud u) {
    vec2 screen = floor(vec2(u.aspect, 1.0) / u.px + 0.5);
    float fs = float(uiScale(screen));
    Px x;
    x.g = ivec2(floor(u.p / u.px / fs));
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

int uiGlyphW(int g) {
    return g < 0 || g >= UI_GLYPH_COUNT ? UI_SPACE_W : UI_GLYPH_W[g];
}

/** Coverage of glyph g at its local pixel l (top left origin). */
float uiGlyph(int g, ivec2 l) {
    if (g < 0 || g >= UI_GLYPH_COUNT || l.x < 0 || l.y < 0 || l.x >= UI_GLYPH_W[g] || l.y >= UI_GLYPH_H) return 0.0;
    return texelFetch(UiSampler, ivec2(UI_GLYPH_X[g] + l.x, UI_GLYPH_Y + l.y), 0).a;
}

/** Coverage of one glyph drawn m times larger with its top left at the origin of q. */
float uiGlyphAt(ivec2 q, int g, int m) {
    if (q.x < 0 || q.y < 0) return 0.0;
    return uiGlyph(g, q / m);
}

int uiLabelWidth(int label) {
    int n = hudLabelLen(label);
    int w = 0;
    for (int i = 0; i < 16; i++) {
        if (i >= n) break;
        w += uiGlyphW(hudLabelChar(label, i)) + 1;
    }
    return max(w - 1, 0);
}

/** Coverage of a label (q from its top left, m = pixel size). */
float uiLabelAt(ivec2 q, int label, int m) {
    if (q.x < 0 || q.y < 0 || q.y >= UI_GLYPH_H * m) return 0.0;
    ivec2 l = q / m;
    int x = l.x;
    int n = hudLabelLen(label);
    for (int i = 0; i < 16; i++) {
        if (i >= n) break;
        int g = hudLabelChar(label, i);
        int w = uiGlyphW(g);
        if (x < w) return uiGlyph(g, ivec2(x, l.y));
        x -= w + 1;
        if (x < 0) return 0.0;
    }
    return 0.0;
}

/** Width of a number (digits are 5 wide). */
int uiNumberWidth(int value, int minDigits) {
    return max(hudDigits(max(value, 0)), minDigits) * 6 - 1;
}

/** Coverage of a number (q from its top left, m = pixel size). */
float uiNumberAt(ivec2 q, int value, int minDigits, int m) {
    if (q.x < 0 || q.y < 0 || q.y >= UI_GLYPH_H * m) return 0.0;
    ivec2 l = q / m;
    int v = max(value, 0);
    int n = max(hudDigits(v), minDigits);
    int i = l.x / 6;
    int cx = l.x - i * 6;
    if (i >= n || cx >= 5) return 0.0;
    return uiGlyph(hudDigitAt(v, n, i), ivec2(cx, l.y));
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
 * Panel in the fishing gauge's frame style: 1 px rim (rimHi on the top half, rimLo below), a black
 * line, translucent navy inside with a teal first row.
 */
void uiPanel(inout vec3 color, ivec2 q, ivec2 size, vec3 rimHi, vec3 rimLo, float a) {
    if (!uiIn(q, size)) return;
    int edge = min(min(q.x, q.y), min(size.x - 1 - q.x, size.y - 1 - q.y));
    if (edge == 0) {
        hudOver(color, q.y < size.y / 2 ? rimHi : rimLo, a);
    } else if (edge == 1) {
        hudOver(color, UI_BLACK, a);
    } else {
        hudOver(color, q.y == 2 ? UI_TEAL : UI_NAVY, UI_GLASS * a);
    }
}

void uiPanelPlain(inout vec3 color, ivec2 q, ivec2 size, float a) {
    uiPanel(color, q, size, UI_WHITE, UI_ICE, a);
}

/** Fill pixel of row iq.y in a fill ih rows tall. */
void uiFillPx(inout vec3 color, ivec2 iq, int ih, UiPal p, float a) {
    vec3 c = iq.y == 0 && ih > 1 ? p.hi : iq.y == ih - 1 && ih > 2 ? p.lo : p.mid;
    hudOver(color, c, a);
}

/** Segment cell of the small gauges: 5 px of fill and a 1 px gap, the same in every gauge. */
const int UI_CELL = 6;

/** Outer width of a segmented gauge with uniform cells (UI_CELL) and its black outline. */
int uiSegWidth(int segs) {
    return segs * UI_CELL - 1 + 2;
}

/**
 * Bar in the progress bar style: black outline, translucent navy track (teal first row), the fill
 * (value), the damage trail (value .. trail, warm white) and 1 px segment gaps. Segments are whole
 * cells of (inner width + 1) / segs pixels, so every cell is the same width (size bars with
 * {@link #uiSegWidth}).
 */
void uiBar(inout vec3 color, ivec2 q, ivec2 size, float value, float trail, UiPal p, int segs, float a) {
    if (!uiIn(q, size)) return;
    ivec2 iq = q - 1;
    ivec2 is = size - 2;
    if (!uiIn(iq, is)) {
        hudOver(color, UI_BLACK, a);
        return;
    }
    hudOver(color, iq.y == 0 ? UI_TEAL : UI_NAVY, UI_GLASS * a);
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
            hudOver(color, UI_BLACK, 0.5 * a);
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

/** Five point star, 7x7 (q from its top left). */
bool uiStarBit(ivec2 q) {
    if (q.x < 0 || q.y < 0 || q.x > 6 || q.y > 6) return false;
    // Rows top to bottom, bit 6 = left column
    const int rows[7] = int[7](8, 28, 127, 62, 28, 54, 99);
    return ((rows[q.y] >> (6 - q.x)) & 1) != 0;
}

/** Star with a black outline, 9x9 (q from its top left). */
void uiStar(inout vec3 color, ivec2 q, UiPal p, float a) {
    if (q.x < 0 || q.y < 0 || q.x > 8 || q.y > 8) return;
    ivec2 s = q - 1;
    if (uiStarBit(s)) {
        hudOver(color, s.y <= 2 ? p.hi : s.y <= 4 ? p.mid : p.lo, a);
        return;
    }
    bool near = false;
    for (int dy = -1; dy <= 1; dy++) {
        for (int dx = -1; dx <= 1; dx++) {
            if (abs(dx) + abs(dy) == 1 && uiStarBit(s + ivec2(dx, dy))) near = true;
        }
    }
    if (near) hudOver(color, UI_BLACK, a);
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
        ivec2 o = ivec2(R - 10, R - 5);
        float cov = max(uiGlyphAt(q - o, g, 2), uiGlyphAt(q - o - ivec2(10, 0), g, 2));
        float sh = max(uiGlyphAt(q - o - 2, g, 2), uiGlyphAt(q - o - ivec2(12, 2), g, 2));
        uiInk(color, cov, sh, ink, a);
    } else {
        uiChar(color, q - ivec2(R - 5, R - 5), g, 2, ink, a);
    }
}
#endif
