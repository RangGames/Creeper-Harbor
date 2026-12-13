#ifndef HARBOR_FX_HUD_SHIP_GLSL
#define HARBOR_FX_HUD_SHIP_GLSL
#include <harbor:fx_hud_pixel.glsl>

// Sailing gauge (SH_W_SHIP, Harbor-World ShipFx, proposed): right next to the hotbar, bottom
// aligned with it, so it stays in view while steering; at the right edge above the hotbar line
// when the screen is too narrow. A compass tape on top, the speed in knots with a segmented speed bar, and the
// hull bar that flashes when the hull is hit. Slots: SH_H_SHIP_SPEED (1/100 knot),
// SH_H_SHIP_HEADING (0 = +Z, toward +X), SH_H_SHIP_HULL (ratio), SH_H_SHIP_STATE (SH_SHIP_* bits,
// top speed in knots from SH_SHIP_MAX_SHIFT), SH_H_SHIP_HIT.

/** Glyph of an upper case letter ('A' = 0). */
int hudLetter(int i) {
    return HUD_G_A + i;
}

/**
 * Compass tape centered on q's origin column: ticks every 15 degrees (taller every 45), N E S W
 * letters, a baseline and a caret at the course. halfW = pixels for 75 degrees.
 */
void hudShipCompass(inout vec3 color, ivec2 q, int halfW, float bearing, vec3 col, float a) {
    if (abs(q.x) > halfW + 3 || q.y < 0 || q.y > 9) return;
    float window = radians(75.0);
    // Fade the tape out toward its ends
    float edge = 1.0 - smoothstep(float(halfW) * 0.65, float(halfW), float(abs(q.x)));
    for (int k = 0; k < 24; k++) {
        float b = radians(float(k) * 15.0);
        float dx = mod(b - bearing + PI, TAU) - PI;
        if (abs(dx) > window) continue;
        int x = int(floor(dx / window * float(halfW) + 0.5));
        if (k % 6 == 0) {
            int letter = k == 0 ? 13 : k == 6 ? 4 : k == 12 ? 18 : 22;  // N E S W
            vec3 lc = k == 0 ? uiRed().hi : col;
            int lg = hudLetter(letter);
            hudOver(color, lc, uiGlyphAt(q - ivec2(x - uiGlyphW(lg) / 2, 0), lg, 1) * edge * a);
        } else if (q.x == x) {
            int top = k % 3 == 0 ? 3 : 5;
            if (q.y >= top && q.y <= 6) hudOver(color, UI_ICE, 0.85 * edge * a);
        }
    }
    if (q.y == 7) hudOver(color, col * 0.7, 0.7 * edge * a);
    // Caret pointing up at the course
    if ((q.y == 8 && q.x == 0) || (q.y == 9 && abs(q.x) <= 1)) hudOver(color, UI_WHITE, a);
}

void hudShip(sampler2D bus, Hud u, inout vec3 color) {
    Px x = uiSetup(u);
    // Both bars end at the same column; the hull bar starts right after its label
    int speedW = uiSegWidth(12);
    ivec2 size = ivec2(64 + speedW + 6, 44);
    // Hotbar: 182 GUI pixels centered at the bottom, 22 tall
    int left = x.gui.x / 2 + 91 + 8;
    bool roomy = left + size.x + 4 <= x.gui.x;
    int bottom = roomy ? x.gui.y - 1 : x.gui.y - 26;
    ivec2 o = ivec2(roomy ? left : x.gui.x - 6 - size.x, bottom - size.y);
    ivec2 q = x.g - o;
    if (q.x < -2 || q.x > size.x + 2 || q.y < 0 || q.y > size.y) return;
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
    float pulse = 0.5 + 0.5 * sin(u.now * 0.6);
    UiPal sea = uiBlue();
    vec3 accent = storm ? uiGray().hi : sea.hi;
    float a = x.a;
    q.x -= uiJolt(hit, hitAge);
    uiPanel(color, q, size, UI_RIM, mix(UI_RIM, uiRed().mid, hit), a);
    // Compass (bearing clockwise from north; heading 0 = south)
    float bearing = mod(PI - heading, TAU);
    hudShipCompass(color, q - ivec2(size.x / 2, 4), 48, bearing, accent, a);
    // Speed: 2x number with one decimal, KN, and a bar that fills to the ship's top speed
    int whole = int(floor(knots + 0.05));
    int tenth = int(floor(fract(knots + 0.05) * 10.0));
    vec3 speedCol = driving ? mix(UI_WHITE, sea.hi, 0.25) : UI_ICE;
    ivec2 s0 = ivec2(6, 17);
    int w = uiNumberWidth(whole, 1) * 2;
    uiNumber(color, q - s0, whole, 1, 2, speedCol, a);
    int tx = s0.x + w + uiGlyphW(HUD_G_DOT) * 2;
    uiChar(color, q - ivec2(s0.x + w, s0.y), HUD_G_DOT, 2, speedCol, a);
    uiNumber(color, q - ivec2(tx, s0.y), tenth, 1, 2, speedCol, a);
    ivec2 kn = q - ivec2(tx + uiNumberWidth(tenth, 1) * 2 + 3, s0.y + 5);
    hudOver(color, accent, uiLabelAt(kn, HUD_L_KN, 1) * a);
    float ratio = clamp(knots / top, 0.0, 1.0);
    UiPal sp = driving ? sea : uiMix(sea, uiDim(), 0.4);
    uiBar(color, q - ivec2(64, 20), ivec2(speedW, 5), ratio, ratio, sp, 1, a);
    // Hull bar with its label: 5 px after the label (the gap between KN and the speed bar at two
    // digit speeds), no cell lines
    UiPal hp = low ? uiMix(uiRed(), uiFlash(uiRed(), 1.0), 0.3 * pulse) : uiGreen();
    hp = uiFlash(hp, hit);
    uiLabel(color, q - ivec2(6, 32), HUD_L_HULL, 1, low ? uiRed().hi : UI_ICE, a);
    uiBar(color, q - ivec2(34, 32), ivec2(64 + speedW - 34, 5), hull, hull, hp, 1, a);
}
#endif
