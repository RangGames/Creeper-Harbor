#ifndef HARBOR_FX_HUD_SHIP_GLSL
#define HARBOR_FX_HUD_SHIP_GLSL
#include <harbor:fx_hud_kit.glsl>

// Sailing gauge (SH_W_SHIP, Harbor-World ShipFx, proposed): bottom right, clear of the chat
// (left), the hotbar (center) and the fishing gauge. A compass tape on top, the speed in knots
// with a segmented speed bar, and the hull bar that flashes when the hull is hit. Slots:
// SH_H_SHIP_SPEED (1/100 knot), SH_H_SHIP_HEADING (0 = +Z, toward +X), SH_H_SHIP_HULL (ratio),
// SH_H_SHIP_STATE (SH_SHIP_* bits, top speed in knots from SH_SHIP_MAX_SHIFT), SH_H_SHIP_HIT.

/** Glyph of an upper case letter ('A' = 0). */
int hudLetter(int i) {
    return HUD_G_A + i;
}

/** Compass tape: ticks every 15 degrees, N E S W letters, a caret at the course. */
void hudShipCompass(inout vec3 color, Hud u, vec2 c, float halfW, float bearing, vec3 col, float a) {
    float window = radians(75.0);
    float th = 0.0095 * u.k;
    if (abs(u.p.y - c.y) > th * 2.2 || abs(u.p.x - c.x) > halfW + th) return;
    // Fade the tape out toward its ends
    float edge = 1.0 - smoothstep(halfW * 0.7, halfW, abs(u.p.x - c.x));
    float ink = 1e3;
    float major = 1e3;
    for (int k = 0; k < 24; k++) {
        float b = radians(float(k) * 15.0);
        float dx = mod(b - bearing + PI, TAU) - PI;
        if (abs(dx) > window) continue;
        float x = c.x + dx / window * halfW;
        bool cardinal = k % 6 == 0;
        if (cardinal) {
            int letter = k == 0 ? 13 : k == 6 ? 4 : k == 12 ? 18 : 22;  // N E S W
            float lh = th * 1.25;
            float d = hudChar(u.p, vec2(x - hudAdvance(lh) * 0.5, c.y + lh * 0.5), lh, 0.0, hudLetter(letter));
            major = min(major, d);
        } else {
            float len = k % 3 == 0 ? th * 0.75 : th * 0.4;
            ink = min(ink, hudBox(u.p, vec2(x, c.y + th * 0.55 - len), vec2(u.px * 0.6, len)));
        }
    }
    hudOver(color, vec3(0.85, 0.92, 1.0), hudCover(ink, u.px) * 0.7 * edge * a);
    hudInk(color, u, major, th * 1.25, 0.09, col, 0.5, edge * a);
    // Caret under the tape and a thin baseline
    float caret = hudDiamond(u.p, vec2(c.x, c.y + th * 1.55), th * 0.45);
    hudOver(color, col, hudCover(caret, u.px) * a);
    color += col * hudHalo(caret, u.px * 3.0) * 0.35 * u.glow * a;
    float base = hudBox(u.p, vec2(c.x, c.y + th * 0.95), vec2(halfW, u.px * 0.5));
    hudOver(color, col * 0.6, hudCover(base, u.px) * 0.6 * edge * a);
}

void hudShip(sampler2D bus, Hud u, inout vec3 color) {
    float k = u.k;
    float R = u.aspect - 0.03 * k;
    vec2 ph = vec2(0.15 * k, 0.052);
    vec2 pc = vec2(R - ph.x, 0.89);
    if (u.p.y < pc.y - ph.y - 0.02 || u.p.y > pc.y + ph.y + 0.02 || u.p.x < pc.x - ph.x - 0.04 * k) return;
    float knots = float(hudU(bus, SH_H_SHIP_SPEED)) / 100.0;
    float heading = float(hudU(bus, SH_H_SHIP_HEADING)) / 65536.0 * TAU;
    float hull = hudR(bus, SH_H_SHIP_HULL);
    int state = hudU(bus, SH_H_SHIP_STATE);
    float top = max(float((state >> SH_SHIP_MAX_SHIFT) & 255), 1.0);
    bool storm = (state & SH_SHIP_STORM) != 0;
    bool driving = (state & SH_SHIP_DRIVING) != 0;
    bool low = (state & SH_SHIP_LOW) != 0;
    float hitAge = hudAge(bus, SH_H_SHIP_HIT, u.now);
    float hit = hudPop(hitAge, 10.0);
    float shake = sin(hitAge * 3.0) * 0.003 * hit * k * u.glow;
    float pulse = 0.5 + 0.5 * sin(u.now * 0.6);
    vec3 sea = vec3(0.35, 0.85, 1.0);
    vec3 red = vec3(1.0, 0.25, 0.2);
    vec3 accent = storm ? mix(vec3(0.75, 0.8, 1.0), red, hit) : mix(sea, red, hit);
    float a = u.fade;
    pc.x += shake;
    hudPanel(color, u, pc, ph, 0.3, accent, a);
    // Compass (bearing clockwise from north; heading 0 = south)
    float bearing = mod(PI - heading, TAU);
    hudShipCompass(color, u, vec2(pc.x + 0.012 * k, pc.y - 0.03), ph.x * 0.82, bearing, accent, a);
    // Speed: big number, KN, and a bar that fills to the ship's top speed
    float nh = 0.03 * k;
    float x0 = pc.x - ph.x + 0.03 * k;
    float y0 = pc.y + 0.021;
    int whole = int(floor(knots + 0.05));
    int tenth = int(floor(fract(knots + 0.05) * 10.0));
    float nd = hudNumberTracked(u.p, vec2(x0, y0), nh, 0.2, whole, 1, 0, 1.12);
    float nw = hudNumberWidth(hudDigits(whole), nh, 1.12);
    float sh = nh * 0.55;
    float dotD = hudChar(u.p, vec2(x0 + nw, y0), sh, 0.2, HUD_G_DOT);
    float frac = hudNumber(u.p, vec2(x0 + nw + hudAdvance(sh) * 0.55, y0), sh, 0.2, tenth, 1, 0);
    vec3 speedCol = driving ? mix(vec3(1.0), sea, 0.25) : vec3(0.82, 0.88, 0.95);
    hudInkClean(color, u, nd, nh, 0.1, speedCol, 0.6, a);
    hudInk(color, u, min(dotD, frac), sh, 0.09, speedCol, 0.3, a);
    float kx = x0 + nw + hudAdvance(sh) * 1.7;
    float kh = nh * 0.42;
    float kd = min(hudChar(u.p, vec2(kx, y0), kh, 0.2, hudLetter(10)),
            hudChar(u.p, vec2(kx + hudAdvance(kh), y0), kh, 0.2, hudLetter(13)));
    hudInk(color, u, kd, kh, 0.08, accent, 0.3, a);
    vec2 bc = vec2(pc.x + 0.07 * k, pc.y + 0.006);
    vec2 bh = vec2(0.065 * k, 0.0055);
    float ratio = clamp(knots / top, 0.0, 1.0);
    hudBar(color, u, bc, bh, 0.3, 12, ratio, ratio, driving ? sea : sea * 0.7, 0.0, a);
    // Hull bar with its label
    float hh = 0.0105 * k;
    vec2 hc = vec2(pc.x + 0.07 * k, pc.y + 0.03);
    float ld = hudLabel(u.p, vec2(hc.x - bh.x - 0.008 * k, hc.y + hh * 0.5), hh, 0.2, HUD_L_HULL, 2);
    vec3 hullCol = mix(vec3(0.45, 1.0, 0.6), red, max(low ? 0.6 + 0.4 * pulse : 0.0, hit));
    hudInk(color, u, ld, hh, 0.08, hullCol, 0.3, a);
    hudBar(color, u, hc, vec2(bh.x, 0.0045), 0.3, 10, hull, hull, hullCol, hit, a);
}
#endif
