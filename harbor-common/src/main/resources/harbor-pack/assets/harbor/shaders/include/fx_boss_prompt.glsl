#ifndef HARBOR_FX_BOSS_PROMPT_GLSL
#define HARBOR_FX_BOSS_PROMPT_GLSL
#include <harbor:fx_hud.glsl>

// Boss prompts (Harbor-Boss BossPrompts, proposed): what used to be a subtitle, drawn in the HUD's
// pixel art style from this viewer's prompt slots on the boss page (PR_*): QTE key caps, the dodge
// and pull key with arrows, the danger warning, weak point, mud on the line and the fall countdown.
// Overlay pass, after the HUD. Words use the HUD glyph atlas (digits, ! and A-Z).

const int PR_W_DODGE = 0;
const int PR_W_PULL = 1;
const int PR_W_DANGER = 2;
const int PR_W_COUNTER = 3;
const int PR_W_WEAK_POINT = 4;
const int PR_W_THROW_NOW = 5;
const int PR_W_MUD = 6;
const int PR_W_HOLD_ON = 7;
const int PR_W_SNAP = 8;
const int PR_W_SPLASH = 9;
const int PR_W_BACK_IN = 10;
const int PR_W_REVERSE = 11;
const int PR_W_WAIT = 12;
const int PR_W_SPACE = 13;
const int PR_W_SHIFT = 14;
const int PR_W_LINE_PULLED = 15;
const int PR_W_PRESS = 16;
const int PR_WORD_CODES[115] = int[115](21, 32, 21, 24, 22, 33, 38, 29, 29, 21, 18, 31, 24, 22, 35, 20, 32, 38, 31, 37, 22, 35, 40, 22, 18, 28, -1, 33, 32, 26, 31, 37, 37, 25, 35, 32, 40, -1, 31, 32, 40, 30, 38, 21, -1, 32, 31, -1, 29, 26, 31, 22, 25, 32, 29, 21, -1, 32, 31, 36, 31, 18, 33, 17, 36, 33, 29, 18, 36, 25, 17, 19, 18, 20, 28, -1, 26, 31, 35, 22, 39, 22, 35, 36, 22, 40, 18, 26, 37, 36, 33, 18, 20, 22, 36, 25, 26, 23, 37, 29, 26, 31, 22, -1, 33, 38, 29, 29, 22, 21, 33, 35, 22, 36, 36);
const int PR_WORD_AT[18] = int[18](0, 5, 9, 15, 22, 32, 41, 52, 59, 64, 71, 78, 85, 89, 94, 99, 110, 115);
// Right edge in font texels, reset at each word. Checked against UI_ADV by FxPackTest.
const int PR_WORD_ENDS[115] = int[115](38, 79, 117, 157, 189, 34, 72, 101, 130, 38, 76, 115, 155, 187, 221, 39, 80, 118, 157, 191, 223, 257, 54, 86, 124, 159, 171, 205, 246, 259, 298, 332, 34, 73, 107, 148, 202, 214, 253, 294, 348, 48, 86, 124, 136, 177, 216, 228, 257, 270, 309, 341, 39, 80, 109, 147, 159, 200, 239, 34, 73, 111, 145, 160, 34, 68, 97, 135, 169, 208, 223, 34, 72, 111, 146, 158, 171, 210, 34, 66, 104, 136, 170, 204, 236, 54, 92, 105, 139, 34, 68, 106, 145, 177, 34, 73, 86, 116, 150, 29, 42, 81, 113, 125, 159, 197, 226, 255, 287, 325, 34, 68, 100, 134, 168);

const vec3 PR_MUD = vec3(200.0, 135.0, 58.0) / 255.0;
const vec3 PR_AQUA = vec3(0.45, 0.85, 1.0);
const vec3 PR_PURPLE = vec3(0.85, 0.5, 1.0);

int prWordWidth(int w) {
    int width = PR_WORD_ENDS[PR_WORD_AT[w + 1] - 1];
    return (width + UI_HI_R - 1) / UI_HI_R;
}

/** Find the first glyph whose right edge is beyond the sample, in at most four steps. */
float prWordAt(ivec2 q, int w, int m) {
    if (!uiHiRows(q, m) || q.x < -m) return 0.0;
    vec2 t = uiHiPos(q, m);
    int first = PR_WORD_AT[w];
    int last = PR_WORD_AT[w + 1];
    int lo = first;
    int hi = last;
    while (lo < hi) {
        int mid = (lo + hi) / 2;
        if (t.x < float(PR_WORD_ENDS[mid])) hi = mid;
        else lo = mid + 1;
    }
    if (lo >= last) return 0.0;
    if (lo > first) t.x -= float(PR_WORD_ENDS[lo - 1]);
    return uiHiShape(uiHiCov(PR_WORD_CODES[lo], t, uiHiDens(m)), m);
}

/** Word centered on c.x with its top at c.y, with the vanilla style shadow. */
void prWord(inout vec3 color, ivec2 g, ivec2 c, int w, int m, vec3 col, float a) {
    ivec2 q = g - ivec2(c.x - prWordWidth(w) * m / 2, c.y);
    if (q.x < -m || q.y < -m || q.y >= (UI_GLYPH_H + 2) * m) return;
    vec2 coverage = vec2(0.0);
    for (int i = 0; i < 2; ++i) {
        coverage[i] = prWordAt(q - ivec2(i * m), w, m);
    }
    uiInk(color, coverage.x, coverage.y, col, a);
}

/** Cap width of a QTE key code (1 W, 2 S, 3 A, 4 D, 5 space, 6 shift). */
int prCapW(int key) {
    return key >= 5 ? 37 : 23;
}

/** Key cap (q from its top left): rim, black line, dark glass with a lower lip, the key inside. */
void prCap(inout vec3 color, ivec2 q, int key, vec3 rim, vec3 ink, float a) {
    ivec2 size = ivec2(prCapW(key), 23);
    if (!uiIn(q, size)) return;
    bool corner = (q.x == 0 || q.x == size.x - 1) && (q.y == 0 || q.y == size.y - 1);
    if (corner) return;
    int edge = min(min(q.x, q.y), min(size.x - 1 - q.x, size.y - 1 - q.y));
    if (edge == 0) {
        hudOver(color, rim, a);
        return;
    }
    if (edge == 1) {
        hudOver(color, UI_BLACK, a);
        return;
    }
    hudOver(color, q.y >= size.y - 5 ? UI_NAVY * 0.55 : UI_NAVY, 0.85 * a);
    if (key >= 5) {
        int w = key == 5 ? PR_W_SPACE : PR_W_SHIFT;
        ivec2 l = q - ivec2(size.x / 2 - prWordWidth(w) / 2, 8);
        uiInk(color, prWordAt(l, w, 1), prWordAt(l - ivec2(1), w, 1), ink, a);
    } else {
        int g = key == 1 ? 40 : key == 2 ? 36 : key == 3 ? 18 : 21;
        ivec2 l = q - ivec2((size.x - uiGlyphW(g) * 3) / 2, 3);
        uiInk(color, uiGlyphAt(l, g, 3), uiGlyphAt(l - ivec2(1), g, 3), ink, a);
    }
}

/** Arrow chevron pointing to side (q from its tip column's left, 7 rows up and down). */
float prChevron(ivec2 q, int side) {
    int x = side > 0 ? q.x : 6 - q.x;
    int d = x + abs(q.y);
    return x >= 0 && x <= 6 && abs(q.y) <= 6 && (d == 6 || d == 7) ? 1.0 : 0.0;
}

/** Countdown bar centered on c.x. */
void prTimer(inout vec3 color, ivec2 g, ivec2 c, int w, float left, UiPal p, float a) {
    uiBar(color, g - ivec2(c.x - w / 2, c.y), ivec2(w, 4), left, left, p, 1, a);
}

/** Draws this viewer's boss prompt over the finished frame. */
void bossPrompt(sampler2D bus, Scene s, float aspect, inout vec3 color) {
    float px = max(fwidth(s.uv.y), 1e-5);
    if (!busLive(bus)) return;
    int kraw = busU(bus, PR_KIND);
    int kind = kraw & 15;
    if (kind == P_NONE) return;
    int arg = kraw >> 4;
    float age = busAge(bus, PR_START, s.now);
    float ticks = float(max(busU(bus, PR_TICKS), 1));
    if (age > ticks + 8.0) return;
    Hud u;
    u.guiScale = hudU(bus, HUD_H_GUI_SCALE);
    u.p = vec2(s.uv.x * aspect, 1.0 - s.uv.y);
    u.px = px;
    u.aspect = aspect;
    u.now = s.now;
    u.glow = s.intensity >= 2.0 ? 1.0 : 0.5;
    u.fade = 1.0 - smoothstep(ticks, ticks + 8.0, age);
    u.k = clamp(aspect / 1.6, 0.65, 1.0);
    Px x = uiSetup(u);
    ivec2 g = x.g;
    // Anchor: where the vanilla title sits, above the crosshair
    ivec2 c = ivec2(x.gui.x / 2, x.gui.y / 2 - 62);
    if (abs(g.x - c.x) > 130 || g.y < c.y - 20 || g.y > c.y + 50) {
        if (kind != P_WARN) return;
    }
    float a = x.a * hudEaseOut(age / 3.0);
    float left = clamp(1.0 - age / ticks, 0.0, 1.0);
    int state = busU(bus, PR_STATE);
    float jAge = busAge(bus, PR_JUDGED, s.now);
    float pop = hudPop(jAge, 10.0);
    float pulse = 0.5 + 0.5 * sin(s.now * 0.6);
    float blink = step(0.5, fract(s.now * 0.25));

    if (kind == P_QTE) {
        int keys = busU(bus, PR_KEYS);
        int idx = state & 7;
        int n = (state >> 3) & 7;
        bool inv = (state & 64) != 0;
        int ok = (state >> 8) & 31;
        int total = -4;
        for (int i = 0; i < 5; i++) {
            if (i >= n) break;
            total += prCapW((keys >> (i * 3)) & 7) + 4;
        }
        int x0 = c.x - total / 2;
        for (int i = 0; i < 5; i++) {
            if (i >= n) break;
            int k = (keys >> (i * 3)) & 7;
            int w = prCapW(k);
            vec3 rim;
            vec3 ink;
            float ca = a;
            int lift = 0;
            int jolt = 0;
            if (i < idx) {
                bool good = ((ok >> i) & 1) != 0;
                rim = good ? uiGreen().hi : uiRed().hi;
                ink = rim;
                if (i == idx - 1) {
                    lift = int(pop * 3.0);
                    if (!good) jolt = uiJolt(pop, jAge);
                }
            } else if (i == idx) {
                rim = mix(inv ? PR_PURPLE : uiGold().hi, UI_WHITE, 0.35 * pulse);
                ink = UI_WHITE;
                lift = 2;
            } else {
                rim = vec3(0.38, 0.43, 0.53);
                ink = vec3(0.6, 0.65, 0.75);
                ca = a * 0.7;
            }
            prCap(color, g - ivec2(x0 + jolt, c.y - lift), k, rim, ink, ca);
            if (i == idx) {
                UiPal tp = left < 0.3 ? uiRed() : inv ? uiTone(PR_PURPLE) : uiGold();
                uiBar(color, g - ivec2(x0, c.y + 26), ivec2(w, 4), left, left, tp, 1, a);
            }
            x0 += w + 4;
        }
        if (inv) prWord(color, g, ivec2(c.x, c.y - 12), PR_W_REVERSE, 1, PR_PURPLE, a * (0.6 + 0.4 * blink));
        if (idx >= n) prWord(color, g, ivec2(c.x, c.y + 28), PR_W_WAIT, 1, UI_ICE, a);
        return;
    }

    if (kind == P_DODGE || kind == P_PULL) {
        int key = arg & 3;
        int side = key == 1 ? -1 : 1;
        vec3 col = kind == P_DODGE ? mix(uiRed().hi, UI_WHITE, 0.3 * pulse) : uiGold().hi;
        int jolt = 0;
        if (state == 1) col = uiGreen().hi;
        if (state == 2) {
            col = uiRed().hi;
            jolt = uiJolt(pop, jAge);
        }
        int capX = c.x + side * 40 - 11 + jolt;
        prCap(color, g - ivec2(capX, c.y), key == 1 ? 3 : 4, col, UI_WHITE, a);
        // Chevrons marching from the center toward the key
        for (int j = 0; j < 3; j++) {
            float on = state == 0 ? fract(s.now * 0.12 - float(j) * 0.33) : 1.0;
            int cx = c.x + side * (4 + j * 8) - (side > 0 ? 0 : 6);
            float cov = prChevron(g - ivec2(cx, c.y + 11), side);
            hudOver(color, col, cov * a * (0.35 + 0.65 * on));
        }
        prWord(color, g, ivec2(c.x + side * 40, c.y - 11), kind == P_DODGE ? PR_W_DODGE : PR_W_PULL, 1, col, a);
        if (state == 0) prTimer(color, g, ivec2(c.x + side * 40, c.y + 26), 23, left, left < 0.3 ? uiRed() : uiGold(), a);
        return;
    }

    if (kind == P_WARN) {
        // Red pulse along the screen edges
        vec2 e2 = min(s.uv, 1.0 - s.uv) * vec2(aspect, 1.0);
        float edge = 1.0 - smoothstep(0.0, 0.07, min(e2.x, e2.y));
        hudOver(color, vec3(0.9, 0.08, 0.06), edge * edge * 0.45 * (0.55 + 0.45 * pulse) * x.a);
        if (abs(g.x - c.x) > 130 || g.y < c.y - 20 || g.y > c.y + 50) return;
        float fl = 0.65 + 0.35 * blink;
        vec3 red = mix(uiRed().hi, UI_WHITE, 0.25 * pulse);
        int w = prWordWidth(PR_W_DANGER) * 3;
        prWord(color, g, c, PR_W_DANGER, 3, red, a * fl);
        uiChar(color, g - ivec2(c.x - w / 2 - 14, c.y), 17, 3, red, a * fl);
        uiChar(color, g - ivec2(c.x + w / 2 + 8, c.y), 17, 3, red, a * fl);
        prTimer(color, g, ivec2(c.x, c.y + 20), w, left, uiRed(), a);
        if ((arg & 1) != 0) prWord(color, g, ivec2(c.x, c.y + 28), PR_W_COUNTER, 1, uiGold().hi, a * (0.6 + 0.4 * blink));
        return;
    }

    if (kind == P_WEAK) {
        vec3 gold = mix(uiGold().hi, UI_WHITE, 0.3 * pulse);
        prWord(color, g, c, PR_W_WEAK_POINT, 2, gold, a);
        prWord(color, g, ivec2(c.x, c.y + 14), PR_W_THROW_NOW, 1, UI_WHITE, a * (0.6 + 0.4 * blink));
        prTimer(color, g, ivec2(c.x, c.y + 23), prWordWidth(PR_W_WEAK_POINT) * 2, left, uiGold(), a);
        return;
    }

    if (kind == P_SNAG) {
        if (arg == 0) {
            prWord(color, g, c, PR_W_MUD, 2, PR_MUD, a);
            prWord(color, g, ivec2(c.x, c.y + 14), PR_W_HOLD_ON, 1, UI_WHITE, a * (0.6 + 0.4 * blink));
            prTimer(color, g, ivec2(c.x, c.y + 23), prWordWidth(PR_W_MUD) * 2, left, uiTone(PR_MUD), a);
        } else {
            int jolt = uiJolt(hudPop(age, 10.0), age);
            vec3 col = arg == 1 ? uiRed().hi : mix(uiRed().hi, PR_MUD, 0.5);
            prWord(color, g - ivec2(jolt, 0), c, arg == 1 ? PR_W_SNAP : PR_W_LINE_PULLED, arg == 1 ? 3 : 2, col, a);
        }
        return;
    }

    if (kind == P_FALL) {
        prWord(color, g, c, PR_W_SPLASH, 3, PR_AQUA, a);
        int secs = int(ceil(max(ticks - age, 0.0) / 20.0));
        int bw = prWordWidth(PR_W_BACK_IN);
        int nw = uiNumberWidth(secs, 1) * 2;
        int x0 = c.x - (bw + 4 + nw) / 2;
        uiInk(color, prWordAt(g - ivec2(x0, c.y + 22), PR_W_BACK_IN, 1), prWordAt(g - ivec2(x0 + 1, c.y + 23), PR_W_BACK_IN, 1), UI_ICE, a);
        uiNumber(color, g - ivec2(x0 + bw + 4, c.y + 19), secs, 1, 2, UI_WHITE, a);
    }
}
#endif
